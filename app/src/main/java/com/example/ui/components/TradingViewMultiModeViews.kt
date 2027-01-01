package com.example.ui.components

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.data.repository.AtomicMarketSnapshotHub
import com.example.data.repository.Cached52WeekRange
import com.example.data.repository.LiveQuoteSnapshot
import com.example.data.repository.QuoteHub
import com.example.data.repository.TechnicalScoreHub
import com.example.data.repository.TechnicalScoreResult
import com.example.data.repository.UnifiedVolumeGainerEngine
import com.example.data.repository.UnifiedVolumeGainerSnapshot
import com.example.data.repository.VgTimeframe
import com.example.data.repository.VolumeGainerEngine
import com.example.data.repository.VolumeGainerMetric
import com.example.data.repository.AnalystRatingHub
import com.example.data.repository.AnalystRatingSnapshot
import com.example.data.repository.MasterVolumeGainerHub
import com.example.data.repository.VolumeGainerResult
import com.example.domain.indicator.MvgTimeframe
import com.example.domain.indicator.UnifiedScoreEngine
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDropUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import com.example.domain.indicator.AttributeInput
import com.example.domain.indicator.ScreenerAttributeFilter
import com.example.domain.indicator.StockAttributeEngine
import com.example.notifications.ScreenerNewStockAlertTracker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.indicator.SupportResistanceEngine
import com.example.domain.indicator.SupportResistanceOverlay
import com.example.domain.indicator.TechnicalIndicators
import com.example.data.local.FastLocalStateStore
import com.example.data.repository.MarketRepository
import com.example.domain.model.ChartCandleInterval
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.ScoreRating
import com.example.domain.model.TechnicalSummary
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.PortfolioHoldingUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import com.example.GrowApplication
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class TradingViewDisplayMode(val label: String) {
    CARDS("Cards"),
    TABLE("Table"),
    CHARTS("Charts"),
    PULSE("Pulse"),
    HEATMAP("Heatmap")
}

enum class MultiChartDrawType(val label: String) {
    CANDLE("Candle"),
    LINE("Line"),
    AREA("Area")
}

enum class MultiChartEmaOverlayMode(val label: String) {
    EMA_20_50("EMA 20/50"),
    EMA_50_200("EMA 50/200"),
    BOTH("Both")
}

enum class EmaCrossSignal(val label: String, val isBullish: Boolean) {
    GOLDEN_CROSS("Golden Cross", true),
    DEATH_CROSS("Death Cross", false)
}

enum class MultiChartTimeframeOption(
    val label: String,
    val period: ChartPeriodTimeframe,
    val emaPeriod: ChartPeriodTimeframe,
    val interval: ChartCandleInterval,
    val bucketSeconds: Long
) {
    M1("1m", ChartPeriodTimeframe.D1, ChartPeriodTimeframe.D1, ChartCandleInterval.M1, 60L),
    M5("5m", ChartPeriodTimeframe.D1, ChartPeriodTimeframe.W1, ChartCandleInterval.M5, 300L),
    M10("10m", ChartPeriodTimeframe.D1, ChartPeriodTimeframe.W1, ChartCandleInterval.M10, 600L),
    M15("15m", ChartPeriodTimeframe.W1, ChartPeriodTimeframe.M1, ChartCandleInterval.M15, 900L),
    M30("30m", ChartPeriodTimeframe.W1, ChartPeriodTimeframe.M1, ChartCandleInterval.M30, 1800L),
    H1("1h", ChartPeriodTimeframe.M1, ChartPeriodTimeframe.M3, ChartCandleInterval.H1, 3600L),
    D1("1D", ChartPeriodTimeframe.M3, ChartPeriodTimeframe.Y1, ChartCandleInterval.D1, 86400L),
    W1("1W", ChartPeriodTimeframe.Y1, ChartPeriodTimeframe.Y5, ChartCandleInterval.W1, 604800L)
}

val StockChartCardHeight: Dp = 300.dp

data class MultiModeStockItem(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val exchange: String,
    val ltp: Double,
    val changePct: Double,
    val pnlPct: Double? = null,
    val volumeChangePct: Double? = null,
    val holdingValue: Double = 0.0,
    val ts: Int = 0,
    val technicalsByTimeframe: Map<ChartTimeframe, TechnicalSummary> = emptyMap(),
    val fs: Int = 0,
    val rs: Int? = null,
    val returnYtd: Double? = null,
    val return3Y: Double? = null,
    val return5Y: Double? = null,
    val fPct: Double? = null,
    val ss: Int? = null,
    val ms: Int? = null,
    val mas: Int? = null,
    val total: Int? = null,
    val downFrom52WHighPct: Double? = null,
    val upFrom52WLowPct: Double? = null,
    val initialCandles: List<OhlcCandle> = emptyList(),
    val currentVolume: Long = 0L,
    val sourceScreenerName: String? = null,
    val detectedAtMillis: Long? = null,
    val matchedGroups: List<String> = emptyList(),
    val sector: String = "",
    val peRatio: Double? = null,
    val pbRatio: Double? = null,
    val roePct: Double? = null,
    val rocePct: Double? = null,
    val growthPct: Double? = null,
    val marginDeltaPct: Double? = null,
    val marketCapCr: Long? = null,
    val debtToEquity: Double? = null,
    val salesGrowthPct: Double? = null,
    val profitGrowthPct: Double? = null,
    val opmPct: Double? = null,
    val npmPct: Double? = null,
    val ebitdaMarginPct: Double? = null,
    val opmVsSectorPct: Double? = null,
    val attributes: List<String> = emptyList()
)

/**
 * Overlays the single shared atomic [LiveQuoteSnapshot] from [QuoteHub.sharedLiveQuotes] so
 * Price (`ltp`), `1D%`, `volume`, `TS`, and `VG %` tick on the exact same frame across all tabs.
 */
fun MultiModeStockItem.applyLiveQuoteSnapshot(live: LiveQuoteSnapshot?): MultiModeStockItem {
    if (live == null) return this
    val nextLtp = if (live.ltp.isFinite() && live.ltp > 0.0) live.ltp else ltp
    val nextChangePct = if (live.changePct.isFinite()) live.changePct else changePct
    val nextVolume = if (live.volume > 0L) live.volume else currentVolume
    val nextTs = live.tsScore ?: ts
    val nextVg = live.vgPct ?: volumeChangePct
    if (nextLtp == ltp && nextChangePct == changePct && nextVolume == currentVolume &&
        nextTs == ts && nextVg == volumeChangePct
    ) {
        return this
    }
    return copy(
        ltp = nextLtp,
        changePct = nextChangePct,
        currentVolume = nextVolume,
        ts = nextTs,
        volumeChangePct = nextVg
    )
}

private fun resolveVolumeChangePercent(stock: IntradayStock): Double? {
    if (stock.weekAvgVolume > 0L && stock.volume > 0L) {
        return ((stock.volume - stock.weekAvgVolume).toDouble() / stock.weekAvgVolume.toDouble()) * 100.0
    }
    if (stock.oneDayAgoVolume > 0L && stock.volume > 0L) {
        return ((stock.volume - stock.oneDayAgoVolume).toDouble() / stock.oneDayAgoVolume.toDouble()) * 100.0
    }
    if (stock.volumeVsWeekAvgPercent.isFinite() && stock.volumeVsWeekAvgPercent != 0.0) {
        return stock.volumeVsWeekAvgPercent
    }
    return null
}

private fun resolveCandle52WeekRange(
    candles: List<OhlcCandle>,
    nowMillis: Long = System.currentTimeMillis()
): Cached52WeekRange? {
    if (candles.isEmpty()) return null
    val cutoffSec = (nowMillis / 1000L) - 366L * 86_400L
    var maxH = 0.0
    var minL = Double.POSITIVE_INFINITY
    var found = false
    for (c in candles) {
        if (c.timestampSec > 0L && c.timestampSec < cutoffSec) continue
        if (c.high.isFinite() && c.high > 0.0 && c.high > maxH) {
            maxH = c.high
            found = true
        }
        if (c.low.isFinite() && c.low > 0.0 && c.low < minL) {
            minL = c.low
            found = true
        }
    }
    if (!found || maxH <= 0.0 || !minL.isFinite() || minL <= 0.0 || minL > maxH) return null
    return Cached52WeekRange(high52W = maxH, low52W = minL, updatedAtMillis = nowMillis)
}

private fun resolveDownFrom52WHighPct(
    stock: IntradayStock,
    overridePrice: Double? = null,
    cachedRange: Cached52WeekRange? = null
): Double? {
    val ltp = overridePrice?.takeIf { it.isFinite() && it > 0.0 } ?: stock.lastPrice
    if (ltp.isFinite() && ltp > 0.0) {
        val high = stock.week52High.takeIf { it.isFinite() && it > 0.0 }
            ?: cachedRange?.high52W?.takeIf { it.isFinite() && it > 0.0 }
            ?: resolveCandle52WeekRange(
                stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty().ifEmpty { stock.candles }
            )?.high52W
        if (high != null && high.isFinite() && high > 0.0) {
            return (((high - ltp) / high) * 100.0).coerceAtLeast(0.0)
        }
    }
    val cached = stock.downFrom52WHighPercent
    if (cached.isFinite() && cached != 0.0) {
        return abs(cached)
    }
    return null
}

private fun resolveUpFrom52WLowPct(
    stock: IntradayStock,
    overridePrice: Double? = null,
    cachedRange: Cached52WeekRange? = null
): Double? {
    val ltp = overridePrice?.takeIf { it.isFinite() && it > 0.0 } ?: stock.lastPrice
    if (ltp.isFinite() && ltp > 0.0) {
        val low = stock.week52Low.takeIf { it.isFinite() && it > 0.0 }
            ?: cachedRange?.low52W?.takeIf { it.isFinite() && it > 0.0 }
            ?: resolveCandle52WeekRange(
                stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty().ifEmpty { stock.candles }
            )?.low52W
        if (low != null && low.isFinite() && low > 0.0) {
            return (((ltp - low) / low) * 100.0).coerceAtLeast(0.0)
        }
    }
    val cached = stock.upFrom52WLowPercent
    if (cached.isFinite() && cached != 0.0) {
        return cached.coerceAtLeast(0.0)
    }
    return null
}

fun MultiModeStockItem.applyCached52WeekRange(range: Cached52WeekRange?): MultiModeStockItem {
    val ltpValid = ltp.takeIf { it.isFinite() && it > 0.0 } ?: return this
    val needsDown = downFrom52WHighPct == null || !downFrom52WHighPct.isFinite()
    val needsUp = upFrom52WLowPct == null || !upFrom52WLowPct.isFinite()
    if (!needsDown && !needsUp) return this
    val effectiveRange = range ?: resolveCandle52WeekRange(initialCandles) ?: return this
    val nextDown = if (needsDown && effectiveRange.high52W.isFinite() && effectiveRange.high52W > 0.0) {
        (((effectiveRange.high52W - ltpValid) / effectiveRange.high52W) * 100.0).coerceAtLeast(0.0)
    } else downFrom52WHighPct
    val nextUp = if (needsUp && effectiveRange.low52W.isFinite() && effectiveRange.low52W > 0.0) {
        (((ltpValid - effectiveRange.low52W) / effectiveRange.low52W) * 100.0).coerceAtLeast(0.0)
    } else upFrom52WLowPct
    if (nextDown == downFrom52WHighPct && nextUp == upFrom52WLowPct) return this
    return copy(downFrom52WHighPct = nextDown, upFrom52WLowPct = nextUp)
}

fun IntradayStock.toMultiModeStockItem(): MultiModeStockItem {
    val unified = com.example.domain.indicator.UnifiedScoreEngine.resolveOrCompute(this)
    return MultiModeStockItem(
        symbol = metadata.symbol,
        ticker = metadata.ticker.ifBlank { metadata.symbol.substringBefore('.') },
        companyName = metadata.companyName,
        exchange = metadata.exchange,
        ltp = lastPrice.takeIf { it.isFinite() } ?: 0.0,
        changePct = changePercent.takeIf { it.isFinite() } ?: 0.0,
        pnlPct = null,
        volumeChangePct = resolveVolumeChangePercent(this),
        holdingValue = 0.0,
        ts = unified.tsScore,
        technicalsByTimeframe = technicalsByTimeframe,
        fs = unified.fsScore,
        rs = unified.rsScore,
        returnYtd = resolveYtdReturnFromCandles(
            candlesByTimeframe[ChartTimeframe.D1].orEmpty().ifEmpty { candles },
            lastPrice
        ),
        return3Y = unified.rsSummary.return3Y?.takeIf { it.isFinite() }
            ?: returnSummary.return3Y?.takeIf { it.isFinite() },
        return5Y = unified.rsSummary.return5Y?.takeIf { it.isFinite() }
            ?: returnSummary.return5Y?.takeIf { it.isFinite() },
        fPct = unified.ssSummary.pdfQoqPct?.takeIf { it.isFinite() },
        ss = unified.ssScore,
        ms = unified.msScore,
        mas = unified.masScore,
        total = unified.totalScore,
        downFrom52WHighPct = resolveDownFrom52WHighPct(this),
        upFrom52WLowPct = resolveUpFrom52WLowPct(this),
        initialCandles = candles,
        currentVolume = volume,
        sector = metadata.sector,
        peRatio = fundamentalSummary.metrics.peRatio.takeIf { it.isFinite() && it > 0.0 && it != 22.0 && it < 400.0 },
        roePct = fundamentalSummary.metrics.roePct.takeIf { it.isFinite() && it != 0.0 && it != 14.0 && it > -100.0 && it < 200.0 },
        rocePct = fundamentalSummary.metrics.roicPct?.takeIf { it.isFinite() && it > -100.0 && it < 200.0 },
        growthPct = (fundamentalSummary.metrics.profitTtmGrowthPct
            ?: fundamentalSummary.metrics.epsTtmGrowthPct
            ?: fundamentalSummary.metrics.salesTtmGrowthPct
            ?: fundamentalSummary.metrics.yoyGrowthPct.takeIf { it != 0.0 })?.takeIf { it.isFinite() },
        marginDeltaPct = marginSummary.marginDeltaPct?.takeIf { it.isFinite() },
        marketCapCr = metadata.marketCapCr.takeIf { it > 0L },
        debtToEquity = fundamentalSummary.metrics.debtToEquity?.takeIf { it.isFinite() },
        salesGrowthPct = (fundamentalSummary.metrics.salesTtmGrowthPct
            ?: fundamentalSummary.metrics.salesYoyGrowthPct
            ?: fundamentalSummary.metrics.salesQoqYoyGrowthPct)?.takeIf { it.isFinite() },
        profitGrowthPct = (fundamentalSummary.metrics.profitTtmGrowthPct
            ?: fundamentalSummary.metrics.profitYoyGrowthPct
            ?: fundamentalSummary.metrics.epsTtmGrowthPct)?.takeIf { it.isFinite() },
        opmPct = (unified.msSummary.opmPct ?: fundamentalSummary.metrics.operatingMarginPct)?.takeIf { it.isFinite() },
        npmPct = (unified.msSummary.npmPct ?: fundamentalSummary.metrics.netMarginPct)?.takeIf { it.isFinite() },
        ebitdaMarginPct = (unified.msSummary.ebitdaMarginPct ?: fundamentalSummary.metrics.ebitdaMarginPct)?.takeIf { it.isFinite() },
        opmVsSectorPct = unified.msSummary.opmVsSectorPct?.takeIf { it.isFinite() }
    )
}

fun PortfolioHoldingUi.toMultiModeStockItem(): MultiModeStockItem {
    val st = stock
    val sym = st?.metadata?.symbol ?: holding.symbol
    val tick = st?.metadata?.ticker?.takeIf { it.isNotBlank() } ?: sym.substringBefore('.')
    val price = st?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
        ?: holding.avgBuyPrice.takeIf { it.isFinite() && it > 0.0 }
        ?: 0.0
    val effectivePdf = shareholdingPdf ?: st?.shareholdingPdf
    val unified = st?.let {
        val stockWithPdf = if (effectivePdf != null && it.shareholdingPdf != effectivePdf) {
            it.copy(shareholdingPdf = effectivePdf)
        } else {
            it
        }
        com.example.domain.indicator.UnifiedScoreEngine.resolveOrCompute(stockWithPdf)
    }
    return MultiModeStockItem(
        symbol = sym,
        ticker = tick,
        companyName = st?.metadata?.companyName ?: tick,
        exchange = st?.metadata?.exchange ?: "NSE",
        ltp = price,
        changePct = st?.changePercent?.takeIf { it.isFinite() } ?: 0.0,
        pnlPct = pnlPercent.takeIf { it.isFinite() } ?: 0.0,
        volumeChangePct = st?.let(::resolveVolumeChangePercent),
        holdingValue = currentValue.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
        ts = unified?.tsScore ?: 0,
        technicalsByTimeframe = st?.technicalsByTimeframe.orEmpty(),
        fs = unified?.fsScore ?: 0,
        rs = unified?.rsScore,
        returnYtd = st?.let {
            resolveYtdReturnFromCandles(
                it.candlesByTimeframe[ChartTimeframe.D1].orEmpty().ifEmpty { it.candles },
                price
            )
        },
        return3Y = unified?.rsSummary?.return3Y?.takeIf { it.isFinite() }
            ?: st?.returnSummary?.return3Y?.takeIf { it.isFinite() },
        return5Y = unified?.rsSummary?.return5Y?.takeIf { it.isFinite() }
            ?: st?.returnSummary?.return5Y?.takeIf { it.isFinite() },
        fPct = unified?.ssSummary?.pdfQoqPct?.takeIf { it.isFinite() },
        ss = unified?.ssScore,
        ms = unified?.msScore,
        mas = unified?.masScore,
        total = unified?.totalScore,
        downFrom52WHighPct = st?.let { resolveDownFrom52WHighPct(it, overridePrice = price) },
        upFrom52WLowPct = st?.let { resolveUpFrom52WLowPct(it, overridePrice = price) },
        initialCandles = st?.candles.orEmpty(),
        currentVolume = st?.volume ?: 0L,
        sector = st?.metadata?.sector.orEmpty(),
        peRatio = st?.fundamentalSummary?.metrics?.peRatio?.takeIf { it.isFinite() && it > 0.0 && it != 22.0 && it < 400.0 },
        roePct = st?.fundamentalSummary?.metrics?.roePct?.takeIf { it.isFinite() && it != 0.0 && it != 14.0 && it > -100.0 && it < 200.0 },
        rocePct = st?.fundamentalSummary?.metrics?.roicPct?.takeIf { it.isFinite() && it > -100.0 && it < 200.0 },
        growthPct = st?.fundamentalSummary?.metrics?.let { fm ->
            (fm.profitTtmGrowthPct ?: fm.epsTtmGrowthPct ?: fm.salesTtmGrowthPct ?: fm.yoyGrowthPct.takeIf { it != 0.0 })
                ?.takeIf { it.isFinite() }
        },
        marginDeltaPct = st?.marginSummary?.marginDeltaPct?.takeIf { it.isFinite() },
        marketCapCr = st?.metadata?.marketCapCr?.takeIf { it > 0L },
        debtToEquity = st?.fundamentalSummary?.metrics?.debtToEquity?.takeIf { it.isFinite() },
        salesGrowthPct = st?.fundamentalSummary?.metrics?.let { fm ->
            (fm.salesTtmGrowthPct ?: fm.salesYoyGrowthPct ?: fm.salesQoqYoyGrowthPct)?.takeIf { it.isFinite() }
        },
        profitGrowthPct = st?.fundamentalSummary?.metrics?.let { fm ->
            (fm.profitTtmGrowthPct ?: fm.profitYoyGrowthPct ?: fm.epsTtmGrowthPct)?.takeIf { it.isFinite() }
        },
        opmPct = (unified?.msSummary?.opmPct ?: st?.fundamentalSummary?.metrics?.operatingMarginPct)?.takeIf { it.isFinite() },
        npmPct = (unified?.msSummary?.npmPct ?: st?.fundamentalSummary?.metrics?.netMarginPct)?.takeIf { it.isFinite() },
        ebitdaMarginPct = (unified?.msSummary?.ebitdaMarginPct ?: st?.fundamentalSummary?.metrics?.ebitdaMarginPct)?.takeIf { it.isFinite() },
        opmVsSectorPct = unified?.msSummary?.opmVsSectorPct?.takeIf { it.isFinite() }
    )
}

@Composable
fun rememberPersistedTradingViewMode(
    tabKey: String,
    defaultMode: TradingViewDisplayMode = TradingViewDisplayMode.TABLE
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
internal fun rememberPersistedTableTsTimeframe(
    tabKey: String,
    defaultTimeframe: ChartTimeframe = ChartTimeframe.M15,
    syncedTsTimeframe: ChartTimeframe? = null,
    onTsTimeframeChanged: ((ChartTimeframe) -> Unit)? = null
): Pair<ChartTimeframe, (ChartTimeframe) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var timeframe by remember(tabKey) {
        val savedName = syncedTsTimeframe?.name ?: store.getTableTsTimeframe(tabKey)
        val resolved = savedName?.let {
            runCatching { ChartTimeframe.valueOf(it) }.getOrNull()
        } ?: defaultTimeframe
        mutableStateOf(resolved)
    }
    LaunchedEffect(syncedTsTimeframe, tabKey) {
        if (syncedTsTimeframe != null && syncedTsTimeframe != timeframe) {
            timeframe = syncedTsTimeframe
            store.saveTableTsTimeframe(tabKey, syncedTsTimeframe.name)
        }
    }
    val onSelect: (ChartTimeframe) -> Unit = remember(tabKey, store, onTsTimeframeChanged) {
        { next ->
            timeframe = next
            store.saveTableTsTimeframe(tabKey, next.name)
            onTsTimeframeChanged?.invoke(next)
        }
    }
    return timeframe to onSelect
}

@Composable
internal fun rememberPersistedTableVgTimeframe(
    tabKey: String,
    defaultTimeframe: VgTimeframe = VgTimeframe.M15
): Pair<VgTimeframe, (VgTimeframe) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    androidx.compose.runtime.LaunchedEffect(store) {
        com.example.data.repository.UnifiedVolumeGainerEngine.attachPreferencesStore(store)
        com.example.data.repository.MasterVolumeGainerHub.attachPreferencesStore(store)
    }
    val globalTf by com.example.data.repository.UnifiedVolumeGainerEngine.globalTimeframe
        .collectAsStateWithLifecycle()
    val onSelect: (VgTimeframe) -> Unit = remember(tabKey, store) {
        { next ->
            com.example.data.repository.UnifiedVolumeGainerEngine.setGlobalTimeframe(next, store)
            com.example.domain.indicator.MvgTimeframe.fromLabel(next.key)?.let { mvgTf ->
                com.example.data.repository.MasterVolumeGainerHub.setGlobalTimeframe(mvgTf, store)
            }
            store.saveTableVgTimeframe(tabKey, next.name)
        }
    }
    return globalTf to onSelect
}

@Composable
internal fun rememberPersistedTableVgMetric(
    tabKey: String,
    defaultMetric: VolumeGainerMetric = VolumeGainerMetric.PREV
): Pair<VolumeGainerMetric, (VolumeGainerMetric) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var metric by remember(tabKey) {
        val savedName = store.getTableVgMetric(tabKey)
        val resolved = savedName?.let {
            runCatching { VolumeGainerMetric.valueOf(it) }.getOrNull()
        } ?: defaultMetric
        mutableStateOf(resolved)
    }
    val onSelect: (VolumeGainerMetric) -> Unit = remember(tabKey, store) {
        { next ->
            metric = next
            store.saveTableVgMetric(tabKey, next.name)
        }
    }
    return metric to onSelect
}

@Composable
internal fun rememberPersistedAttrFilterMatchAll(
    tabKey: String,
    defaultValue: Boolean = false
): Pair<Boolean, (Boolean) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var matchAll by remember(tabKey) {
        mutableStateOf(store.getAttrFilterMatchAll(tabKey, defaultValue))
    }
    val onSelect: (Boolean) -> Unit = remember(tabKey, store) {
        { next ->
            matchAll = next
            store.saveAttrFilterMatchAll(tabKey, next)
        }
    }
    return matchAll to onSelect
}

@Composable
internal fun rememberPersistedAttrFilterMinMatch(
    tabKey: String,
    defaultValue: Int = 1
): Pair<Int, (Int) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var minMatch by remember(tabKey) {
        mutableStateOf(store.getAttrFilterMinMatch(tabKey, defaultValue).coerceAtLeast(1))
    }
    val onSelect: (Int) -> Unit = remember(tabKey, store) {
        { next ->
            val clamped = next.coerceAtLeast(1)
            minMatch = clamped
            store.saveAttrFilterMinMatch(tabKey, clamped)
        }
    }
    return minMatch to onSelect
}

internal enum class TableReturnPeriod(val label: String, val shortLabel: String) {
    YTD("YTD%", "YTD"),
    Y3("3Y%", "3Y"),
    Y5("5Y%", "5Y")
}

@Composable
internal fun rememberPersistedTableReturnPeriod(
    tabKey: String,
    defaultPeriod: TableReturnPeriod = TableReturnPeriod.Y3
): Pair<TableReturnPeriod, (TableReturnPeriod) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var period by remember(tabKey) {
        val raw = store.getTableReturnPeriod(tabKey)
        val parsed = raw?.let { name -> runCatching { TableReturnPeriod.valueOf(name) }.getOrNull() }
        mutableStateOf(parsed ?: defaultPeriod)
    }
    val onSelect: (TableReturnPeriod) -> Unit = remember(tabKey, store) {
        { next ->
            period = next
            store.saveTableReturnPeriod(tabKey, next.name)
        }
    }
    return period to onSelect
}

internal fun resolveYtdReturnFromCandles(candles: List<OhlcCandle>, ltp: Double): Double? {
    if (!ltp.isFinite() || ltp <= 0.0 || candles.isEmpty()) return null
    val ist = java.util.TimeZone.getTimeZone("Asia/Kolkata")
    val cal = java.util.Calendar.getInstance(ist)
    val sorted = candles.asSequence()
        .filter { it.timestampSec > 0L && it.close.isFinite() && it.close > 0.0 }
        .sortedBy { it.timestampSec }
        .toList()
    if (sorted.isEmpty()) return null
    cal.timeInMillis = sorted.last().timestampSec * 1000L
    val currentYear = cal.get(java.util.Calendar.YEAR)
    var prevYearLastClose: Double? = null
    var currYearFirstClose: Double? = null
    for (c in sorted) {
        cal.timeInMillis = c.timestampSec * 1000L
        val yr = cal.get(java.util.Calendar.YEAR)
        if (yr < currentYear) {
            prevYearLastClose = c.close
        } else if (yr == currentYear && currYearFirstClose == null) {
            currYearFirstClose = c.close
            break
        }
    }
    val baseClose = prevYearLastClose ?: currYearFirstClose ?: return null
    if (!baseClose.isFinite() || baseClose <= 0.0) return null
    return ((ltp - baseClose) / baseClose) * 100.0
}

internal fun MultiModeStockItem.returnPctFor(
    period: TableReturnPeriod,
    unified: com.example.domain.indicator.StockScores?
): Double? = when (period) {
    TableReturnPeriod.YTD -> returnYtd?.takeIf { it.isFinite() }
        ?: resolveYtdReturnFromCandles(initialCandles, ltp)?.takeIf { it.isFinite() }
    TableReturnPeriod.Y3 -> if (unified != null) {
        unified.rsSummary.return3Y?.takeIf { it.isFinite() }
    } else {
        return3Y?.takeIf { it.isFinite() }
    }
    TableReturnPeriod.Y5 -> if (unified != null) {
        unified.rsSummary.return5Y?.takeIf { it.isFinite() }
    } else {
        return5Y?.takeIf { it.isFinite() }
    }
}

@Composable
fun TradingViewModeSwitcherBar(
    selectedMode: TradingViewDisplayMode,
    onSelectMode: (TradingViewDisplayMode) -> Unit,
    tabKey: String,
    modifier: Modifier = Modifier,
    showPulseMode: Boolean = false
) {
    val marketColors = LocalMarketColors.current
    val visibleModes = remember(showPulseMode) {
        if (showPulseMode) {
            listOf(
                TradingViewDisplayMode.CARDS,
                TradingViewDisplayMode.TABLE,
                TradingViewDisplayMode.CHARTS,
                TradingViewDisplayMode.PULSE,
                TradingViewDisplayMode.HEATMAP
            )
        } else {
            listOf(
                TradingViewDisplayMode.CARDS,
                TradingViewDisplayMode.TABLE,
                TradingViewDisplayMode.CHARTS,
                TradingViewDisplayMode.HEATMAP
            )
        }
    }
    val compactText = visibleModes.size > 4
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
            visibleModes.forEach { mode ->
                val isSelected = selectedMode == mode
                val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                val modeAccent = when (mode) {
                    TradingViewDisplayMode.CARDS -> if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)   // Blue/Cyan
                    TradingViewDisplayMode.TABLE -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)   // Emerald/Teal
                    TradingViewDisplayMode.CHARTS -> if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)  // Amber/Gold
                    TradingViewDisplayMode.PULSE -> if (isDark) Color(0xFFFB7185) else Color(0xFFE11D48)   // Pink/Rose
                    TradingViewDisplayMode.HEATMAP -> if (isDark) Color(0xFFA78BFA) else Color(0xFF7C3AED) // Purple/Violet
                }
                val selectedFg = if (isDark && (mode == TradingViewDisplayMode.CHARTS || mode == TradingViewDisplayMode.TABLE || mode == TradingViewDisplayMode.CARDS)) {
                    Color(0xFF0A0F14)
                } else {
                    Color.White
                }
                val icon = when (mode) {
                    TradingViewDisplayMode.CARDS -> Icons.Rounded.ViewAgenda
                    TradingViewDisplayMode.TABLE -> Icons.Rounded.TableChart
                    TradingViewDisplayMode.CHARTS -> Icons.Rounded.ShowChart
                    TradingViewDisplayMode.PULSE -> Icons.Rounded.Newspaper
                    TradingViewDisplayMode.HEATMAP -> Icons.Rounded.GridView
                }
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = if (isSelected) modeAccent else modeAccent.copy(alpha = if (isDark) 0.08f else 0.06f),
                    border = if (isSelected) null else BorderStroke(0.65.dp, modeAccent.copy(alpha = if (isDark) 0.30f else 0.26f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .clickable(role = Role.Tab) { onSelectMode(mode) }
                        .semantics { selected = isSelected }
                        .testTag("${tabKey}_mode_${mode.name.lowercase(Locale.US)}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = "${mode.label} view",
                            tint = if (isSelected) selectedFg else modeAccent.copy(alpha = 0.88f),
                            modifier = Modifier.size(if (compactText) 11.5.dp else 13.dp)
                        )
                        Spacer(modifier = Modifier.width(if (compactText) 2.dp else 3.dp))
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = if (compactText) 9.5.sp else 10.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                            ),
                            color = if (isSelected) selectedFg else modeAccent.copy(alpha = 0.92f),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

fun tableSymbolHeaderColor(isDark: Boolean): Color =
    if (isDark) Color(0xFF38BDF8) else Color(0xFF0369A1)

fun tableColumnHeaderColor(col: CompactTableColumn, isDark: Boolean): Color = when (col) {
    CompactTableColumn.TOTAL -> if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)     // Amber/Gold
    CompactTableColumn.TS -> if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)        // Cyan/Blue
    CompactTableColumn.MAS -> if (isDark) Color(0xFFA78BFA) else Color(0xFF6D28D9)       // Purple/Violet
    CompactTableColumn.FS -> if (isDark) Color(0xFF34D399) else Color(0xFF047857)        // Emerald/Green
    CompactTableColumn.MS -> if (isDark) Color(0xFF2DD4BF) else Color(0xFF0F766E)        // Teal
    CompactTableColumn.RS -> if (isDark) Color(0xFFFB7185) else Color(0xFFBE123C)        // Pink/Rose
    CompactTableColumn.SS -> if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)        // Sky/Blue
    CompactTableColumn.F_PCT -> if (isDark) Color(0xFFFB923C) else Color(0xFFC2410C)     // Orange
    CompactTableColumn.CHG_1D -> if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)    // Green
    CompactTableColumn.PNL -> if (isDark) Color(0xFFFACC15) else Color(0xFFA16207)       // Gold
    CompactTableColumn.VOL_PCT -> if (isDark) Color(0xFF2DD4BF) else Color(0xFF0F766E)   // Teal
    CompactTableColumn.HIGH_52W -> if (isDark) Color(0xFF818CF8) else Color(0xFF4338CA)  // Indigo
    CompactTableColumn.LOW_52W -> if (isDark) Color(0xFF38BDF8) else Color(0xFF0369A1)   // Sky
    CompactTableColumn.RET_3Y -> if (isDark) Color(0xFFF472B6) else Color(0xFFBE185D)    // Rose/Pink
    CompactTableColumn.SOURCE -> if (isDark) Color(0xFF94A3B8) else Color(0xFF475569)    // Slate
    CompactTableColumn.DETECTED -> if (isDark) Color(0xFF94A3B8) else Color(0xFF475569)  // Slate
    CompactTableColumn.ATTRIBUTES -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    CompactTableColumn.VG -> if (isDark) Color(0xFF2DD4BF) else Color(0xFF0F766E)
    CompactTableColumn.AR -> if (isDark) Color(0xFF34D399) else Color(0xFF047857)         // Emerald
    CompactTableColumn.LEADERSHIP -> if (isDark) Color(0xFFF59E0B) else Color(0xFFB45309) // Gold/Amber
}

/**
 * Unified `Cards` | `Table` | `Charts` | `Heatmap` container shared across Screener, Watchlist,
 * and Portfolio tabs so compact Table columns, live OHLC candle fetching, EMA 20/50/200 overlays,
 * and Golden/Death Cross badges behave identically everywhere.
 */
@Composable
fun TradingViewMultiModeContainer(
    tabKey: String,
    items: List<MultiModeStockItem>,
    selectedMode: TradingViewDisplayMode,
    onSelectMode: (TradingViewDisplayMode) -> Unit,
    isPortfolio: Boolean,
    marketRepository: MarketRepository?,
    onStockClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    switcherPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
    collapsibleHeatmapTitle: String? = null,
    watchlistSymbols: Set<String> = emptySet(),
    onToggleWatchlist: ((String) -> Unit)? = null,
    onDeleteStock: ((String) -> Unit)? = null,
    onAnalyzeClick: ((String) -> Unit)? = null,
    cardsContent: @Composable () -> Unit
) {
    Column(modifier = modifier.fillMaxSize()) {
        TradingViewModeSwitcherBar(
            selectedMode = selectedMode,
            onSelectMode = onSelectMode,
            tabKey = tabKey,
            modifier = Modifier.padding(switcherPadding)
        )

        Spacer(modifier = Modifier.height(4.dp))

        when (selectedMode) {
            TradingViewDisplayMode.TABLE -> {
                TradingViewCompactTable(
                    items = items,
                    isPortfolio = isPortfolio,
                    onStockClick = onStockClick,
                    tabKey = tabKey,
                    watchlistSymbols = watchlistSymbols,
                    onToggleWatchlist = onToggleWatchlist,
                    onDeleteStock = onDeleteStock,
                    onAnalyzeClick = onAnalyzeClick,
                    modifier = Modifier.weight(1f)
                )
            }
            TradingViewDisplayMode.CHARTS -> {
                TradingViewWideChartsList(
                    items = items,
                    marketRepository = marketRepository,
                    onStockClick = onStockClick,
                    showEma50And200 = true,
                    isPriorityLive = isPortfolio ||
                        tabKey.equals("portfolio", ignoreCase = true) ||
                        tabKey.equals("watchlist", ignoreCase = true),
                    modifier = Modifier.weight(1f)
                )
            }
            TradingViewDisplayMode.HEATMAP -> {
                TradingViewCompactHeatmap(
                    items = items,
                    isPortfolio = isPortfolio,
                    collapsibleHeaderTitle = collapsibleHeatmapTitle,
                    onStockClick = onStockClick,
                    modifier = Modifier.weight(1f)
                )
            }
            TradingViewDisplayMode.CARDS,
            TradingViewDisplayMode.PULSE -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    cardsContent()
                }
            }
        }
    }
}

internal enum class CompactTableSortCol(val label: String) {
    SYMBOL("Symbol"),
    CHG("1D%"),
    PNL("P&L%"),
    SOURCE("Source"),
    DETECTED_AT("Detected"),
    VOL_PCT("Vol %"),
    VG_SCORE("VG Score"),
    HIGH_52W_DOWN("52W High ↓"),
    LOW_52W_UP("52W Low ↑"),
    TS("TS"),
    FS("FS"),
    RS("RS"),
    RET_3Y("3Y%"),
    F_PCT("F%"),
    SS("SS"),
    MS("MS"),
    MAS("MAS"),
    TOTAL("OSS"),
    VG("MVG"),
    AR("AR")
}

/**
 * Toggleable columns in [TradingViewCompactTable]. `Symbol` stays pinned on the left so users
 * can always identify each row, while every metric column can be hidden or re-enabled globally
 * across Screener, Portfolio, Watchlist, and New Stocks Watchlist.
 */
enum class CompactTableColumn(
    val label: String,
    val portfolioOnly: Boolean = false,
    val newStocksOnly: Boolean = false,
    val screenerOnly: Boolean = false,
    val peerAllowed: Boolean = false
) {
    // Canonical sequence across ALL tables:
    // Symbol | D% | TS (MTF▾) | VG (MTF▾) | VG% | H% | L% | OSS | FS▾ | MS▾ | RS▾ | SS▾ | AR | SSA
    CHG_1D("D%", peerAllowed = true),
    TS("TS MTF", peerAllowed = true),
    VG("MVG", peerAllowed = true),
    VOL_PCT("VG%", peerAllowed = true),
    HIGH_52W("H%", peerAllowed = true),
    LOW_52W("L%", peerAllowed = true),
    TOTAL("OSS", peerAllowed = true),
    FS("FS", peerAllowed = true),
    MS("MS", peerAllowed = true),
    RS("RS", peerAllowed = true),
    SS("SS", peerAllowed = true),
    AR("AR", peerAllowed = true),
    LEADERSHIP("SSA", peerAllowed = true),
    // Context / optional columns
    PNL("P&L%", portfolioOnly = true),
    SOURCE("Source", newStocksOnly = true),
    DETECTED("Detected", newStocksOnly = true),
    F_PCT("F%"),
    RET_3Y("3Y%"),
    MAS("MAS"),
    ATTRIBUTES("Attributes", screenerOnly = true);

    fun isApplicable(isPortfolio: Boolean, showNewStocksColumns: Boolean): Boolean = when {
        this == MAS || this == RET_3Y -> false
        portfolioOnly -> isPortfolio
        newStocksOnly -> showNewStocksColumns
        screenerOnly -> !isPortfolio && !showNewStocksColumns
        else -> true
    }

    companion object {
        val canonicalPeerColumns: List<CompactTableColumn> = listOf(
            CHG_1D, TS, VG, VOL_PCT, HIGH_52W, LOW_52W, TOTAL, FS, MS, RS, SS, AR, LEADERSHIP
        )
    }
}

enum class CompactTableColumnGroup(val label: String) {
    PERFORMANCE("Performance"),
    TECHNICAL_VOLUME("Technical & Volume"),
    FUNDAMENTALS("Fundamentals & Valuation"),
    SHAREHOLDING("Shareholding"),
    RATINGS_ATTRIBUTES("Ratings & Attributes")
}

val CompactTableColumn.group: CompactTableColumnGroup
    get() = when (this) {
        CompactTableColumn.CHG_1D,
        CompactTableColumn.PNL,
        CompactTableColumn.HIGH_52W,
        CompactTableColumn.LOW_52W,
        CompactTableColumn.RET_3Y -> CompactTableColumnGroup.PERFORMANCE

        CompactTableColumn.TS,
        CompactTableColumn.VG,
        CompactTableColumn.VOL_PCT,
        CompactTableColumn.MAS -> CompactTableColumnGroup.TECHNICAL_VOLUME

        CompactTableColumn.TOTAL,
        CompactTableColumn.FS,
        CompactTableColumn.MS,
        CompactTableColumn.RS -> CompactTableColumnGroup.FUNDAMENTALS

        CompactTableColumn.SS,
        CompactTableColumn.F_PCT -> CompactTableColumnGroup.SHAREHOLDING

        CompactTableColumn.AR,
        CompactTableColumn.LEADERSHIP,
        CompactTableColumn.ATTRIBUTES,
        CompactTableColumn.SOURCE,
        CompactTableColumn.DETECTED -> CompactTableColumnGroup.RATINGS_ATTRIBUTES
    }

val CompactTableColumn.shortDescription: String
    get() = when (this) {
        CompactTableColumn.CHG_1D -> "Daily % change"
        CompactTableColumn.TS -> "Multi-timeframe Technical Score"
        CompactTableColumn.VG -> "Master Volume Gainer (0–100, colored by Pressure Status)"
        CompactTableColumn.VOL_PCT -> "Raw volume % vs previous / SMA"
        CompactTableColumn.HIGH_52W -> "% below 52-week high"
        CompactTableColumn.LOW_52W -> "% above 52-week low"
        CompactTableColumn.TOTAL -> "Overall Stock Score (0–100)"
        CompactTableColumn.FS -> "Fundamentals score & ratios"
        CompactTableColumn.MS -> "Margin score & trends"
        CompactTableColumn.RS -> "Return score & periods"
        CompactTableColumn.SS -> "Shareholding score & trends"
        CompactTableColumn.AR -> "Analyst consensus rating (≤90d)"
        CompactTableColumn.LEADERSHIP -> "Sector / industry leadership & badges"
        CompactTableColumn.PNL -> "Unrealized P&L %"
        CompactTableColumn.SOURCE -> "Origin screener name"
        CompactTableColumn.DETECTED -> "First detected timestamp"
        CompactTableColumn.F_PCT -> "QoQ holding delta %"
        CompactTableColumn.RET_3Y -> "3-year return %"
        CompactTableColumn.MAS -> "Moving average score"
        CompactTableColumn.ATTRIBUTES -> "Attribute tags under symbol"
    }

private fun CompactTableSortCol.toTableColumn(): CompactTableColumn? = when (this) {
    CompactTableSortCol.SYMBOL -> null
    CompactTableSortCol.CHG -> CompactTableColumn.CHG_1D
    CompactTableSortCol.PNL -> CompactTableColumn.PNL
    CompactTableSortCol.SOURCE -> CompactTableColumn.SOURCE
    CompactTableSortCol.DETECTED_AT -> CompactTableColumn.DETECTED
    CompactTableSortCol.VOL_PCT -> CompactTableColumn.VOL_PCT
    CompactTableSortCol.VG_SCORE -> CompactTableColumn.VOL_PCT
    CompactTableSortCol.HIGH_52W_DOWN -> CompactTableColumn.HIGH_52W
    CompactTableSortCol.LOW_52W_UP -> CompactTableColumn.LOW_52W
    CompactTableSortCol.TS -> CompactTableColumn.TS
    CompactTableSortCol.FS -> CompactTableColumn.FS
    CompactTableSortCol.RS -> CompactTableColumn.RS
    CompactTableSortCol.RET_3Y -> CompactTableColumn.RET_3Y
    CompactTableSortCol.F_PCT -> CompactTableColumn.F_PCT
    CompactTableSortCol.SS -> CompactTableColumn.SS
    CompactTableSortCol.MS -> CompactTableColumn.MS
    CompactTableSortCol.MAS -> CompactTableColumn.MAS
    CompactTableSortCol.TOTAL -> CompactTableColumn.TOTAL
    CompactTableSortCol.VG -> CompactTableColumn.VG
    CompactTableSortCol.AR -> CompactTableColumn.AR
}

/**
 * Shared reactive store for hidden Table View columns and custom column order.
 * Supports BOTH per-table overrides (persisted via [FastLocalStateStore]) and global
 * `Apply to All Tables` preferences across Screener, Master Quality Screener, Dynamic Setups,
 * Portfolio, Watchlist, New Stocks Watchlist, and Peer Comparison.
 */
object TableColumnPreferences {
    private const val CURRENT_SCHEMA_VER = 2
    private val defaultHiddenColumns: Set<CompactTableColumn> = setOf(CompactTableColumn.F_PCT)

    @Volatile
    private var initialized = false
    private val _hiddenColumns = MutableStateFlow<Set<CompactTableColumn>>(defaultHiddenColumns)
    val hiddenColumns: StateFlow<Set<CompactTableColumn>> = _hiddenColumns.asStateFlow()

    private val _columnOrder = MutableStateFlow<List<CompactTableColumn>>(
        CompactTableColumn.entries.filter { it != CompactTableColumn.MAS && it != CompactTableColumn.RET_3Y }
    )
    val columnOrder: StateFlow<List<CompactTableColumn>> = _columnOrder.asStateFlow()

    private val _hiddenByTable = MutableStateFlow<Map<String, Set<CompactTableColumn>>>(emptyMap())
    val hiddenByTable: StateFlow<Map<String, Set<CompactTableColumn>>> = _hiddenByTable.asStateFlow()

    private val _orderByTable = MutableStateFlow<Map<String, List<CompactTableColumn>>>(emptyMap())
    val orderByTable: StateFlow<Map<String, List<CompactTableColumn>>> = _orderByTable.asStateFlow()

    private fun normalizeOrder(rawNames: List<String>): List<CompactTableColumn> {
        val result = ArrayList<CompactTableColumn>(CompactTableColumn.entries.size)
        val seen = HashSet<CompactTableColumn>(CompactTableColumn.entries.size)
        for (name in rawNames) {
            val col = runCatching { CompactTableColumn.valueOf(name) }.getOrNull() ?: continue
            if (col == CompactTableColumn.MAS || col == CompactTableColumn.RET_3Y) continue
            if (seen.add(col)) result.add(col)
        }
        for (col in CompactTableColumn.entries) {
            if (col == CompactTableColumn.MAS || col == CompactTableColumn.RET_3Y) continue
            if (seen.add(col)) {
                if (col == CompactTableColumn.AR) {
                    val ssaIdx = result.indexOf(CompactTableColumn.LEADERSHIP)
                    if (ssaIdx >= 0) result.add(ssaIdx, col) else result.add(col)
                } else {
                    result.add(col)
                }
            }
        }
        return result
    }

    fun ensureInitialized(context: android.content.Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val store = FastLocalStateStore(context.applicationContext)
            val savedVer = store.getTableColumnSchemaVersion()
            if (savedVer < CURRENT_SCHEMA_VER) {
                store.clearAllTableColumnOrders()
                val migratedHidden = defaultHiddenColumns.mapTo(LinkedHashSet()) { it.name }
                store.saveTableHiddenColumns(migratedHidden)
                store.saveTableColumnOrder(emptyList())
                store.saveTableColumnSchemaVersion(CURRENT_SCHEMA_VER)
                _hiddenColumns.value = defaultHiddenColumns
                _columnOrder.value = normalizeOrder(emptyList())
                _hiddenByTable.value = emptyMap()
                _orderByTable.value = emptyMap()
            } else {
                val rawHidden = store.getTableHiddenColumns()
                _hiddenColumns.value = rawHidden.mapNotNull { name ->
                    runCatching { CompactTableColumn.valueOf(name) }.getOrNull()
                }.toSet()
                _columnOrder.value = normalizeOrder(store.getTableColumnOrder())
            }
            initialized = true
        }
    }

    fun ensureTableLoaded(context: android.content.Context, tableKey: String) {
        ensureInitialized(context)
        val store = FastLocalStateStore(context.applicationContext)
        if (!_hiddenByTable.value.containsKey(tableKey)) {
            val saved = store.getTableHiddenColumnsFor(tableKey)
            if (saved != null) {
                val parsed = saved.mapNotNull { name ->
                    runCatching { CompactTableColumn.valueOf(name) }.getOrNull()
                }.toSet()
                _hiddenByTable.value = _hiddenByTable.value + (tableKey to parsed)
            }
        }
        if (!_orderByTable.value.containsKey(tableKey)) {
            val savedOrder = store.getTableColumnOrderFor(tableKey)
            if (savedOrder != null) {
                _orderByTable.value = _orderByTable.value + (tableKey to normalizeOrder(savedOrder))
            }
        }
    }

    fun resolveHidden(
        tableKey: String,
        hiddenByTable: Map<String, Set<CompactTableColumn>>,
        globalHidden: Set<CompactTableColumn>
    ): Set<CompactTableColumn> = hiddenByTable[tableKey] ?: globalHidden

    fun resolveOrder(
        tableKey: String,
        orderByTable: Map<String, List<CompactTableColumn>>,
        globalOrder: List<CompactTableColumn>
    ): List<CompactTableColumn> = orderByTable[tableKey] ?: globalOrder

    fun hasTableOverride(
        tableKey: String,
        hiddenByTable: Map<String, Set<CompactTableColumn>>,
        orderByTable: Map<String, List<CompactTableColumn>>
    ): Boolean = hiddenByTable.containsKey(tableKey) || orderByTable.containsKey(tableKey)

    fun setColumnVisible(
        context: android.content.Context,
        column: CompactTableColumn,
        visible: Boolean,
        tableKey: String? = null,
        applyToAll: Boolean = true
    ) {
        ensureInitialized(context)
        val store = FastLocalStateStore(context.applicationContext)
        if (!applyToAll && tableKey != null) {
            ensureTableLoaded(context, tableKey)
            val current = _hiddenByTable.value[tableKey] ?: _hiddenColumns.value
            val next = if (visible) current - column else current + column
            _hiddenByTable.value = _hiddenByTable.value + (tableKey to next)
            store.saveTableHiddenColumnsFor(tableKey, next.mapTo(LinkedHashSet()) { it.name })
        } else {
            val current = _hiddenColumns.value
            val next = if (visible) current - column else current + column
            _hiddenColumns.value = next
            store.saveTableHiddenColumns(next.mapTo(LinkedHashSet()) { it.name })
            if (tableKey != null && _hiddenByTable.value.containsKey(tableKey)) {
                _hiddenByTable.value = _hiddenByTable.value - tableKey
                store.clearTableColumnOverridesFor(tableKey)
            }
            // Clear all per-table hidden overrides so global choice applies cleanly to every table
            val existingKeys = _hiddenByTable.value.keys.toList()
            if (existingKeys.isNotEmpty()) {
                _hiddenByTable.value = emptyMap()
                existingKeys.forEach { store.clearTableColumnOverridesFor(it) }
            }
        }
    }

    fun swapColumns(
        context: android.content.Context,
        column: CompactTableColumn,
        targetColumn: CompactTableColumn,
        tableKey: String? = null,
        applyToAll: Boolean = true
    ) {
        if (column == targetColumn) return
        ensureInitialized(context)
        val store = FastLocalStateStore(context.applicationContext)
        if (!applyToAll && tableKey != null) {
            ensureTableLoaded(context, tableKey)
            val current = (_orderByTable.value[tableKey] ?: _columnOrder.value).toMutableList()
            val fromIdx = current.indexOf(column)
            val toIdx = current.indexOf(targetColumn)
            if (fromIdx < 0 || toIdx < 0) return
            current[fromIdx] = targetColumn
            current[toIdx] = column
            _orderByTable.value = _orderByTable.value + (tableKey to current)
            store.saveTableColumnOrderFor(tableKey, current.map { it.name })
        } else {
            val current = _columnOrder.value.toMutableList()
            val fromIdx = current.indexOf(column)
            val toIdx = current.indexOf(targetColumn)
            if (fromIdx < 0 || toIdx < 0) return
            current[fromIdx] = targetColumn
            current[toIdx] = column
            _columnOrder.value = current
            store.saveTableColumnOrder(current.map { it.name })
            val existingKeys = _orderByTable.value.keys.toList()
            if (existingKeys.isNotEmpty()) {
                _orderByTable.value = emptyMap()
                existingKeys.forEach { store.clearTableColumnOverridesFor(it) }
            }
        }
    }

    fun showAll(context: android.content.Context) {
        ensureInitialized(context)
        if (_hiddenColumns.value.isEmpty()) return
        _hiddenColumns.value = emptySet()
        FastLocalStateStore(context.applicationContext).saveTableHiddenColumns(emptySet())
    }

    fun resetAll(
        context: android.content.Context,
        tableKey: String? = null,
        applyToAll: Boolean = true
    ) {
        ensureInitialized(context)
        val store = FastLocalStateStore(context.applicationContext)
        if (!applyToAll && tableKey != null) {
            _hiddenByTable.value = _hiddenByTable.value - tableKey
            _orderByTable.value = _orderByTable.value - tableKey
            store.clearTableColumnOverridesFor(tableKey)
        } else {
            val allKeys = (_hiddenByTable.value.keys + _orderByTable.value.keys).toSet()
            _hiddenColumns.value = defaultHiddenColumns
            _columnOrder.value = normalizeOrder(emptyList())
            _hiddenByTable.value = emptyMap()
            _orderByTable.value = emptyMap()
            store.saveTableHiddenColumns(defaultHiddenColumns.mapTo(LinkedHashSet()) { it.name })
            store.saveTableColumnOrder(emptyList())
            store.saveTableColumnSchemaVersion(CURRENT_SCHEMA_VER)
            allKeys.forEach { store.clearTableColumnOverridesFor(it) }
        }
    }
}

internal fun ChartTimeframe.compactTableLabel(): String = when (this) {
    ChartTimeframe.M1 -> "1m"
    ChartTimeframe.M5 -> "5m"
    ChartTimeframe.M10 -> "10m"
    ChartTimeframe.M15 -> "15m"
    ChartTimeframe.M30 -> "30m"
    ChartTimeframe.H1 -> "1h"
    ChartTimeframe.D1 -> "1D"
    ChartTimeframe.W1 -> "1W"
}

internal fun MultiModeStockItem.tsScoreFor(
    timeframe: ChartTimeframe,
    hubScores: Map<String, TechnicalScoreResult> = emptyMap()
): Int = TechnicalScoreHub.resolve(hubScores, symbol, timeframe)?.score
    ?: technicalsByTimeframe[timeframe]?.technicalScore
    ?: ts

internal fun MultiModeStockItem.tsRatingFor(
    timeframe: ChartTimeframe,
    hubScores: Map<String, TechnicalScoreResult> = emptyMap()
): ScoreRating = TechnicalScoreHub.resolve(hubScores, symbol, timeframe)?.scoreRating
    ?: technicalsByTimeframe[timeframe]?.technicalRating
    ?: TechnicalIndicators.ratingForScore(ts)

internal fun formatCompactVolPercent(volPct: Double?): String {
    if (volPct == null || !volPct.isFinite()) return "—"
    val rounded = volPct.roundToLong()
    return when {
        abs(rounded) >= 10_000L -> {
            val k = rounded / 1_000L
            if (k > 0L) "+${k}k%" else "${k}k%"
        }
        rounded > 0L -> "+${rounded}%"
        rounded < 0L -> "${rounded}%"
        else -> "0%"
    }
}

internal fun formatIndianShortVolume(volume: Long): String {
    if (volume <= 0L) return ""
    return when {
        volume >= 10_000_000L -> {
            val cr = volume / 10_000_000.0
            if (cr >= 100.0) String.format(Locale.US, "%.0fCr", cr)
            else String.format(Locale.US, "%.1fCr", cr).replace(".0Cr", "Cr")
        }
        volume >= 100_000L -> {
            val l = volume / 100_000.0
            if (l >= 100.0) String.format(Locale.US, "%.0fL", l)
            else String.format(Locale.US, "%.1fL", l).replace(".0L", "L")
        }
        volume >= 1_000L -> {
            val k = volume / 1_000.0
            if (k >= 100.0) String.format(Locale.US, "%.0fK", k)
            else String.format(Locale.US, "%.1fK", k).replace(".0K", "K")
        }
        else -> volume.toString()
    }
}

internal fun formatCompact52WDownPercent(downPct: Double?): String {
    if (downPct == null || !downPct.isFinite()) return "—"
    return when {
        downPct < 0.05 -> "0.0%"
        downPct >= 100.0 -> String.format(Locale.US, "-%.0f%%", downPct)
        else -> String.format(Locale.US, "-%.1f%%", downPct)
    }
}

internal fun formatCompact52WUpPercent(upPct: Double?): String {
    if (upPct == null || !upPct.isFinite()) return "—"
    return when {
        upPct < 0.05 -> "0.0%"
        upPct >= 1_000.0 -> String.format(Locale.US, "+%.1fk%%", upPct / 1_000.0)
        upPct >= 100.0 -> String.format(Locale.US, "+%.0f%%", upPct)
        else -> String.format(Locale.US, "+%.1f%%", upPct)
    }
}

internal fun MultiModeStockItem.vgChangePctFor(
    metric: VolumeGainerMetric,
    vgMap: Map<String, VolumeGainerResult>
): Double? {
    val resolved = VolumeGainerEngine.resolve(vgMap, symbol)
    return resolved?.changePercentFor(metric)?.takeIf { it.isFinite() }
}

internal fun sortCompactTableItems(
    items: List<MultiModeStockItem>,
    sortCol: CompactTableSortCol,
    sortAsc: Boolean,
    tsTimeframe: ChartTimeframe,
    hubScores: Map<String, TechnicalScoreResult> = emptyMap(),
    vgMetric: VolumeGainerMetric = VolumeGainerMetric.PREV,
    vgMap: Map<String, VolumeGainerResult> = emptyMap(),
    unifiedMap: Map<String, com.example.domain.indicator.StockScores> = emptyMap(),
    uvgMap: Map<String, UnifiedVolumeGainerSnapshot> = emptyMap(),
    mvgMap: Map<String, com.example.domain.indicator.MvgSymbolSnapshot> = emptyMap(),
    vgTimeframe: VgTimeframe = VgTimeframe.M15,
    returnPeriod: TableReturnPeriod = TableReturnPeriod.Y3,
    fsMetric: FsSubMetric = FsSubMetric.SCORE,
    msMetric: MsSubMetric = MsSubMetric.SCORE,
    rsMetric: RsSubMetric = RsSubMetric.SCORE,
    ssMetric: SsSubMetric = SsSubMetric.SCORE,
    analystRatings: Map<String, AnalystRatingSnapshot> = emptyMap()
): List<MultiModeStockItem> {
    if (items.isEmpty()) return emptyList()
    val unique = items.distinctBy { it.symbol }
    fun fsValOf(item: MultiModeStockItem): Double? {
        val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
        return resolveFsSubMetricValue(
            metric = fsMetric,
            scores = u,
            fallbackFs = item.fs,
            fallbackRoe = item.roePct,
            fallbackRoce = item.rocePct,
            fallbackPe = item.peRatio,
            fallbackPb = item.pbRatio,
            fallbackDebtEq = item.debtToEquity,
            fallbackSalesGrowth = item.salesGrowthPct,
            fallbackProfitGrowth = item.profitGrowthPct ?: item.growthPct,
            fallbackMarketCapCr = item.marketCapCr
        )
    }
    fun rsValOf(item: MultiModeStockItem): Double? {
        val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
        return resolveRsSubMetricValue(
            metric = rsMetric,
            scores = u,
            fallbackRs = item.rs,
            fallbackYtd = item.returnYtd,
            fallback3Y = item.return3Y,
            fallback5Y = item.return5Y
        )
    }
    fun retOf(item: MultiModeStockItem): Double? {
        val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
        return item.returnPctFor(returnPeriod, u)
    }
    fun fPctOf(item: MultiModeStockItem): Double? {
        val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
        return if (u != null) u.ssSummary.pdfQoqPct?.takeIf { it.isFinite() } else item.fPct?.takeIf { it.isFinite() }
    }
    fun ssValOf(item: MultiModeStockItem): Double? {
        val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
        return resolveSsSubMetricValue(
            metric = ssMetric,
            scores = u,
            fallbackSs = item.ss,
            fallbackFPct = item.fPct
        )
    }
    fun msValOf(item: MultiModeStockItem): Double? {
        val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
        return resolveMsSubMetricValue(
            metric = msMetric,
            scores = u,
            fallbackMs = item.ms,
            fallbackOpm = item.opmPct,
            fallbackNpm = item.npmPct,
            fallbackEbitda = item.ebitdaMarginPct,
            fallbackMarginDelta = item.marginDeltaPct,
            fallbackOpmVsSector = item.opmVsSectorPct
        )
    }
    fun masOf(item: MultiModeStockItem): Int? {
        val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
        return if (u != null) u.tsScore else item.ts
    }
    fun totalOf(item: MultiModeStockItem): Int? {
        val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
        return if (u != null) u.totalScore else item.total
    }
    return when (sortCol) {
        CompactTableSortCol.SYMBOL -> unique.sortedWith(
            if (sortAsc) compareBy { it.ticker.uppercase(Locale.US) }
            else compareByDescending { it.ticker.uppercase(Locale.US) }
        )
        CompactTableSortCol.CHG -> unique.sortedWith(
            if (sortAsc) compareBy { it.changePct }
            else compareByDescending { it.changePct }
        )
        CompactTableSortCol.PNL -> unique.sortedWith(
            compareBy<MultiModeStockItem> { it.pnlPct == null }
                .thenComparing(
                    if (sortAsc) compareBy { it.pnlPct ?: 0.0 }
                    else compareByDescending { it.pnlPct ?: 0.0 }
                )
        )
        CompactTableSortCol.SOURCE -> unique.sortedWith(
            compareBy<MultiModeStockItem> { it.sourceScreenerName.isNullOrBlank() }
                .thenComparing(
                    if (sortAsc) compareBy { (it.sourceScreenerName ?: "").uppercase(Locale.US) }
                    else compareByDescending { (it.sourceScreenerName ?: "").uppercase(Locale.US) }
                )
        )
        CompactTableSortCol.DETECTED_AT -> unique.sortedWith(
            compareBy<MultiModeStockItem> { (it.detectedAtMillis ?: 0L) <= 0L }
                .thenComparing(
                    if (sortAsc) compareBy { it.detectedAtMillis ?: 0L }
                    else compareByDescending { it.detectedAtMillis ?: 0L }
                )
        )
        CompactTableSortCol.VOL_PCT -> unique.sortedWith(
            compareBy<MultiModeStockItem> { it.vgChangePctFor(vgMetric, vgMap) == null }
                .thenComparing(
                    if (sortAsc) compareBy { it.vgChangePctFor(vgMetric, vgMap) ?: 0.0 }
                    else compareByDescending { it.vgChangePctFor(vgMetric, vgMap) ?: 0.0 }
                )
        )
        CompactTableSortCol.VG_SCORE -> unique.sortedWith(
            compareBy<MultiModeStockItem> {
                VolumeGainerEngine.resolve(vgMap, it.symbol)?.takeIf { r -> r.hasData } == null
            }.thenComparing(
                if (sortAsc) compareBy { VolumeGainerEngine.resolve(vgMap, it.symbol)?.takeIf { r -> r.hasData }?.vgScore ?: 0 }
                else compareByDescending { VolumeGainerEngine.resolve(vgMap, it.symbol)?.takeIf { r -> r.hasData }?.vgScore ?: 0 }
            )
        )
        CompactTableSortCol.HIGH_52W_DOWN -> unique.sortedWith(
            compareBy<MultiModeStockItem> { it.downFrom52WHighPct == null || !it.downFrom52WHighPct.isFinite() }
                .thenComparing(
                    if (sortAsc) compareBy { it.downFrom52WHighPct ?: 0.0 }
                    else compareByDescending { it.downFrom52WHighPct ?: 0.0 }
                )
        )
        CompactTableSortCol.LOW_52W_UP -> unique.sortedWith(
            compareBy<MultiModeStockItem> { it.upFrom52WLowPct == null || !it.upFrom52WLowPct.isFinite() }
                .thenComparing(
                    if (sortAsc) compareBy { it.upFrom52WLowPct ?: 0.0 }
                    else compareByDescending { it.upFrom52WLowPct ?: 0.0 }
                )
        )
        CompactTableSortCol.TS -> unique.sortedWith(
            if (sortAsc) compareBy { it.tsScoreFor(tsTimeframe, hubScores) }
            else compareByDescending { it.tsScoreFor(tsTimeframe, hubScores) }
        )
        CompactTableSortCol.FS -> unique.sortedWith(
            compareBy<MultiModeStockItem> { fsValOf(it) == null }
                .thenComparing(
                    if (sortAsc) compareBy { fsValOf(it) ?: 0.0 }
                    else compareByDescending { fsValOf(it) ?: 0.0 }
                )
        )
        CompactTableSortCol.RS -> unique.sortedWith(
            compareBy<MultiModeStockItem> { rsValOf(it) == null }
                .thenComparing(
                    if (sortAsc) compareBy { rsValOf(it) ?: 0.0 }
                    else compareByDescending { rsValOf(it) ?: 0.0 }
                )
        )
        CompactTableSortCol.RET_3Y -> unique.sortedWith(
            compareBy<MultiModeStockItem> { retOf(it) == null }
                .thenComparing(
                    if (sortAsc) compareBy { retOf(it) ?: 0.0 }
                    else compareByDescending { retOf(it) ?: 0.0 }
                )
        )
        CompactTableSortCol.F_PCT -> unique.sortedWith(
            compareBy<MultiModeStockItem> { fPctOf(it) == null }
                .thenComparing(
                    if (sortAsc) compareBy { fPctOf(it) ?: 0.0 }
                    else compareByDescending { fPctOf(it) ?: 0.0 }
                )
        )
        CompactTableSortCol.SS -> unique.sortedWith(
            compareBy<MultiModeStockItem> { ssValOf(it) == null }
                .thenComparing(
                    if (sortAsc) compareBy { ssValOf(it) ?: 0.0 }
                    else compareByDescending { ssValOf(it) ?: 0.0 }
                )
        )
        CompactTableSortCol.MS -> unique.sortedWith(
            compareBy<MultiModeStockItem> { msValOf(it) == null }
                .thenComparing(
                    if (sortAsc) compareBy { msValOf(it) ?: 0.0 }
                    else compareByDescending { msValOf(it) ?: 0.0 }
                )
        )
        CompactTableSortCol.MAS -> unique.sortedWith(
            compareBy<MultiModeStockItem> { masOf(it) == null }
                .thenComparing(
                    if (sortAsc) compareBy { masOf(it) ?: 0 }
                    else compareByDescending { masOf(it) ?: 0 }
                )
        )
        CompactTableSortCol.TOTAL -> unique.sortedWith(
            compareBy<MultiModeStockItem> { totalOf(it) == null }
                .thenComparing(
                    if (sortAsc) compareBy { totalOf(it) ?: 0 }
                    else compareByDescending { totalOf(it) ?: 0 }
                )
        )
        CompactTableSortCol.VG -> {
            val mvgTf = com.example.domain.indicator.MvgTimeframe.fromLabel(vgTimeframe.key)
                ?: com.example.domain.indicator.MvgTimeframe.M15
            unique.sortedWith(
                compareBy<MultiModeStockItem> {
                    com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.symbol, mvgTf)?.score == null
                }.thenComparing(
                    if (sortAsc) compareBy { com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.symbol, mvgTf)?.score ?: 0 }
                    else compareByDescending { com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.symbol, mvgTf)?.score ?: 0 }
                )
            )
        }
        CompactTableSortCol.AR -> {
            val nowMs = System.currentTimeMillis()
            unique.sortedWith(
                compareBy<MultiModeStockItem> {
                    AnalystRatingHub.resolveFreshForSort(analystRatings, it.symbol, nowMs) == null
                }.thenComparing(
                    if (sortAsc) compareBy {
                        AnalystRatingHub.resolveFreshForSort(analystRatings, it.symbol, nowMs)?.sortScore() ?: 0.0
                    } else compareByDescending {
                        AnalystRatingHub.resolveFreshForSort(analystRatings, it.symbol, nowMs)?.sortScore() ?: 0.0
                    }
                )
            )
        }
    }
}

/**
 * Mode 1: Compact full-fit Table (`Symbol`, `1D%`, `P&L%` for Portfolio, `Vol %`, `52W High ↓`,
 * `52W Low ↑`, interactive multi-timeframe `TS`, `FS`, `RS`, `F%`, `SS`, `MS`) with `LTP` and
 * `EMA` hidden so every metric fits cleanly on screen without horizontal clipping, plus tap-to-sort
 * headers.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun TradingViewCompactTable(
    items: List<MultiModeStockItem>,
    isPortfolio: Boolean,
    onStockClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    tabKey: String = if (isPortfolio) "portfolio" else "screener",
    syncedTsTimeframe: ChartTimeframe? = null,
    onTsTimeframeChanged: ((ChartTimeframe) -> Unit)? = null,
    showNewStocksColumns: Boolean = false,
    onDeleteStock: ((String) -> Unit)? = null,
    onAnalyzeClick: ((String) -> Unit)? = null,
    watchlistSymbols: Set<String> = emptySet(),
    onToggleWatchlist: ((String) -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val context = LocalContext.current
    remember(context, tabKey) { TableColumnPreferences.ensureTableLoaded(context, tabKey) }
    LaunchedEffect(context) {
        AnalystRatingHub.attachPreferencesStore(FastLocalStateStore(context.applicationContext))
    }
    val analystRatings by AnalystRatingHub.ratings.collectAsStateWithLifecycle()
    val refreshingArSymbols by AnalystRatingHub.refreshingSymbols.collectAsStateWithLifecycle()
    val tableScope = rememberCoroutineScope()
    val arHydrationSymbols = remember(items, isPortfolio) {
        if (items.isEmpty()) emptyList()
        else items.take(if (isPortfolio) 40 else 25).map { it.symbol }.distinct()
    }
    LaunchedEffect(arHydrationSymbols, context) {
        if (arHydrationSymbols.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    com.example.GrowApplication.from(context)?.enrichmentRepository?.fetchLiveAnalystRatingsBatch(
                        symbols = arHydrationSymbols,
                        maxConcurrency = 3,
                        maxBatchSize = 25,
                        forceRefresh = false
                    )
                }
            }
        }
    }
    val globalHidden by TableColumnPreferences.hiddenColumns.collectAsStateWithLifecycle()
    val globalOrder by TableColumnPreferences.columnOrder.collectAsStateWithLifecycle()
    val hiddenByTable by TableColumnPreferences.hiddenByTable.collectAsStateWithLifecycle()
    val orderByTable by TableColumnPreferences.orderByTable.collectAsStateWithLifecycle()
    val hiddenColumns = remember(tabKey, hiddenByTable, globalHidden) {
        TableColumnPreferences.resolveHidden(tabKey, hiddenByTable, globalHidden)
    }
    val columnOrder = remember(tabKey, orderByTable, globalOrder) {
        TableColumnPreferences.resolveOrder(tabKey, orderByTable, globalOrder)
    }
    var showColumnPicker by remember { mutableStateOf(false) }

    val showAttributeControls = !isPortfolio && !showNewStocksColumns &&
        (tabKey.startsWith("screener") || tabKey == "master_quality" || tabKey == "dynamic_setups")
    val showAttributeBadges = showAttributeControls && CompactTableColumn.ATTRIBUTES !in hiddenColumns

    val orderedApplicableColumns = remember(columnOrder, isPortfolio, showNewStocksColumns) {
        columnOrder.filter { it.isApplicable(isPortfolio, showNewStocksColumns) }
    }
    val visibleOrderedColumns = remember(orderedApplicableColumns, hiddenColumns) {
        orderedApplicableColumns.filter { it !in hiddenColumns }
    }
    val isCustomOrder = remember(columnOrder) {
        columnOrder != CompactTableColumn.entries.filter {
            it != CompactTableColumn.MAS && it != CompactTableColumn.RET_3Y
        }
    }
    val hiddenApplicableCount = orderedApplicableColumns.size - visibleOrderedColumns.size
    val applicableColumns = orderedApplicableColumns

    val listState = rememberLazyListState()
    var sortCol by rememberSaveable("tv_table_sort_col_$tabKey") {
        mutableStateOf(if (showNewStocksColumns) CompactTableSortCol.DETECTED_AT else CompactTableSortCol.CHG)
    }
    var sortAsc by rememberSaveable("tv_table_sort_asc_$tabKey") { mutableStateOf(false) }
    val (selectedTsTimeframe, onSelectTsTimeframe) = rememberPersistedTableTsTimeframe(
        tabKey = tabKey,
        defaultTimeframe = ChartTimeframe.M15,
        syncedTsTimeframe = syncedTsTimeframe,
        onTsTimeframeChanged = onTsTimeframeChanged
    )
    val (selectedVgMetric, onSelectVgMetric) = rememberPersistedTableVgMetric(
        tabKey = tabKey,
        defaultMetric = VolumeGainerMetric.PREV
    )
    val (selectedVgTimeframe, onSelectVgTimeframe) = rememberPersistedTableVgTimeframe(
        tabKey = tabKey,
        defaultTimeframe = VgTimeframe.M15
    )
    val (selectedReturnPeriod, onSelectReturnPeriod) = rememberPersistedTableReturnPeriod(
        tabKey = tabKey,
        defaultPeriod = TableReturnPeriod.Y3
    )
    val (selectedFsMetric, onSelectFsMetric) = rememberPersistedFsSubMetric(tabKey)
    val (selectedMsMetric, onSelectMsMetric) = rememberPersistedMsSubMetric(tabKey)
    val (selectedRsMetric, onSelectRsMetric) = rememberPersistedRsSubMetric(tabKey)
    val (selectedSsMetric, onSelectSsMetric) = rememberPersistedSsSubMetric(tabKey)
    var showTsTimeframeMenu by remember { mutableStateOf(false) }
    var showVgTimeframeMenu by remember { mutableStateOf(false) }
    var showVgMetricMenu by remember { mutableStateOf(false) }
    var showReturnPeriodMenu by remember { mutableStateOf(false) }
    var popoverStockSymbol by remember { mutableStateOf<String?>(null) }
    var rsPopoverSymbol by remember { mutableStateOf<String?>(null) }
    var ssPopoverSymbol by remember { mutableStateOf<String?>(null) }
    var masPopoverSymbol by remember { mutableStateOf<String?>(null) }
    var contextMenuStock by remember { mutableStateOf<MultiModeStockItem?>(null) }
    var showSymbolSearch by rememberSaveable("tv_table_search_open_$tabKey") { mutableStateOf(false) }
    var symbolSearchQuery by rememberSaveable("tv_table_search_query_$tabKey") { mutableStateOf("") }

    val effectiveSortCol = when {
        !isPortfolio && sortCol == CompactTableSortCol.PNL -> CompactTableSortCol.CHG
        !showNewStocksColumns && (sortCol == CompactTableSortCol.SOURCE || sortCol == CompactTableSortCol.DETECTED_AT) -> CompactTableSortCol.CHG
        sortCol.toTableColumn()?.let { it in hiddenColumns } == true -> when {
            showNewStocksColumns && CompactTableColumn.DETECTED !in hiddenColumns -> CompactTableSortCol.DETECTED_AT
            CompactTableColumn.CHG_1D !in hiddenColumns -> CompactTableSortCol.CHG
            else -> CompactTableSortCol.SYMBOL
        }
        else -> sortCol
    }

    val atomicSnapshot by AtomicMarketSnapshotHub.snapshot.collectAsStateWithLifecycle()
    val hubScores = atomicSnapshot.hubScores
    val vgMap = atomicSnapshot.vgResults
    val uvgMap = atomicSnapshot.unifiedVgResults
    val mvgMap = atomicSnapshot.mvgResults
    val unifiedMap = atomicSnapshot.unifiedScores
    val liveQuotes = atomicSnapshot.liveQuotes
    val ranges52W = atomicSnapshot.ranges52W



    val liveItems = remember(items, liveQuotes, ranges52W) {
        val deduped = items.distinctBy { it.symbol.trim().uppercase(Locale.US) }
        deduped.map { item ->
            val withLive = if (liveQuotes.isEmpty()) item
            else item.applyLiveQuoteSnapshot(QuoteHub.resolveLiveSnapshot(liveQuotes, item.symbol))
            withLive.applyCached52WeekRange(
                AtomicMarketSnapshotHub.resolve52WeekRange(ranges52W, item.symbol)
            )
        }
    }

    val normalizedWatchlist = remember(watchlistSymbols) {
        watchlistSymbols.mapTo(HashSet(watchlistSymbols.size * 2)) {
            it.trim().uppercase(Locale.US)
        }
    }

    var attributeTagsBySymbol by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    LaunchedEffect(liveItems, unifiedMap) {
        attributeTagsBySymbol = withContext(Dispatchers.Default) {
            val inputs = liveItems.map { item ->
                val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
                AttributeInput(
                    symbol = item.symbol,
                    sector = item.sector,
                    tot = u?.ossScore ?: u?.totalScore ?: item.total,
                    fs = u?.fsScore ?: item.fs,
                    ts = u?.tsScore ?: item.ts,
                    rs = u?.rsScore ?: item.rs,
                    ss = u?.ssScore ?: item.ss,
                    fPct = u?.ssSummary?.pdfQoqPct?.takeIf { it.isFinite() } ?: item.fPct,
                    yoyGrowthPct = item.growthPct,
                    peRatio = item.peRatio,
                    pbRatio = item.pbRatio,
                    roePct = item.roePct,
                    rocePct = item.rocePct,
                    marginDeltaPct = item.marginDeltaPct,
                    mas = u?.masScore ?: item.mas,
                    coveragePct = u?.coveragePct ?: 100,
                    isLimitedHistory = u?.isLimitedHistory ?: false
                )
            }
            val computed = StockAttributeEngine.computeTagsBySymbol(inputs)
            if (inputs.size >= 40) {
                StockAttributeEngine.publishCachedTags(computed)
                computed
            } else {
                computed.mapValues { (sym, localTags) ->
                    val cached = StockAttributeEngine.resolveCachedTags(sym).orEmpty()
                    if (cached.isEmpty()) localTags else (cached + localTags).distinct()
                }
            }
        }
    }

    // Render cached snapshot immediately at 0ms; perform ALL UnifiedScoreEngine/UVGE sorting & filtering
    // strictly on Dispatchers.Default in the LaunchedEffect below.
    var sortedItems by remember {
        mutableStateOf(liveItems)
    }

    LaunchedEffect(
        liveItems,
        symbolSearchQuery,
        effectiveSortCol,
        sortAsc,
        selectedTsTimeframe,
        selectedVgTimeframe,
        selectedReturnPeriod,
        selectedFsMetric,
        selectedMsMetric,
        selectedRsMetric,
        selectedSsMetric,
        hubScores,
        selectedVgMetric,
        vgMap,
        uvgMap,
        mvgMap,
        unifiedMap,
        attributeTagsBySymbol,
        analystRatings
    ) {
        val computed = withContext(Dispatchers.Default) {
            val q = symbolSearchQuery.trim()
            val deduped = liveItems.distinctBy { it.symbol.trim().uppercase(Locale.US) }
            val filtered = if (q.isEmpty()) {
                deduped
            } else {
                deduped.filter { item ->
                    item.ticker.contains(q, ignoreCase = true) ||
                        item.symbol.contains(q, ignoreCase = true) ||
                        item.companyName.contains(q, ignoreCase = true)
                }
            }
            sortCompactTableItems(
                items = filtered,
                sortCol = effectiveSortCol,
                sortAsc = sortAsc,
                tsTimeframe = selectedTsTimeframe,
                hubScores = hubScores,
                vgMetric = selectedVgMetric,
                vgMap = vgMap,
                unifiedMap = unifiedMap,
                uvgMap = uvgMap,
                mvgMap = mvgMap,
                vgTimeframe = selectedVgTimeframe,
                returnPeriod = selectedReturnPeriod,
                fsMetric = selectedFsMetric,
                msMetric = selectedMsMetric,
                rsMetric = selectedRsMetric,
                ssMetric = selectedSsMetric,
                analystRatings = analystRatings
            )
        }
        sortedItems = computed
    }

    fun onTapHeader(col: CompactTableSortCol) {
        if (sortCol == col) {
            sortAsc = !sortAsc
        } else {
            sortCol = col
            sortAsc = col == CompactTableSortCol.SYMBOL
        }
    }

    val horizontalScrollState = rememberScrollState()
    val hasRowActions = onToggleWatchlist != null || onAnalyzeClick != null || onDeleteStock != null
    val symbolColWidth = 78.dp + 20.dp + 22.dp // Symbol label + inline Search icon + compact Tune / MoreVert slot
    val pctColWidth = 54.dp
    val sourceColWidth = 78.dp
    val detectedColWidth = 78.dp
    val metricColWidth = 56.dp
    val tsColWidth = 60.dp
    val scoreColWidth = 42.dp
    val subMetricColWidth = 56.dp
    val ret3yColWidth = 58.dp
    val arColWidth = 54.dp
    val ssaColWidth = 132.dp
    val dividerColor = marketColors.cardBorder.copy(alpha = 0.85f)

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
                    .heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                val symbolHeaderAccent = tableSymbolHeaderColor(isDarkTheme)
                val gearAccent = if (isDarkTheme) Color(0xFF2DD4BF) else Color(0xFF0F766E)
                val gearActive = hiddenApplicableCount > 0 || isCustomOrder
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .width(symbolColWidth)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(start = 4.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onTapHeader(CompactTableSortCol.SYMBOL) }
                            .padding(start = 2.dp, top = 2.dp, bottom = 2.dp)
                    ) {
                        Text(
                            text = "Symbol",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = symbolHeaderAccent,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (effectiveSortCol == CompactTableSortCol.SYMBOL) {
                            Icon(
                                imageVector = if (sortAsc) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                                contentDescription = null,
                                tint = symbolHeaderAccent,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                showSymbolSearch = !showSymbolSearch
                                if (!showSymbolSearch) symbolSearchQuery = ""
                            }
                            .testTag("tv_table_symbol_search_btn_$tabKey")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search symbol or company",
                            tint = if (showSymbolSearch || symbolSearchQuery.isNotBlank()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                marketColors.subtleText
                            },
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { showColumnPicker = true }
                            .testTag("tv_table_columns_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Customize columns",
                            tint = if (gearActive) gearAccent else marketColors.subtleText,
                            modifier = Modifier.size(13.5.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(34.dp)
                        .background(dividerColor)
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clipToBounds()
                        .horizontalScroll(horizontalScrollState)
                        .padding(start = 2.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    visibleOrderedColumns.forEach { col ->
                        val headerTint = tableColumnHeaderColor(col, isDarkTheme)
                        when (col) {
                            CompactTableColumn.CHG_1D -> {
                                CompactSortHeader(
                                    label = "D%",
                                    modifier = Modifier.width(pctColWidth),
                                    active = effectiveSortCol == CompactTableSortCol.CHG,
                                    ascending = sortAsc,
                                    accentColor = headerTint
                                ) { onTapHeader(CompactTableSortCol.CHG) }
                            }
                            CompactTableColumn.PNL -> {
                                CompactSortHeader(
                                    label = "P&L%",
                                    modifier = Modifier.width(pctColWidth),
                                    active = effectiveSortCol == CompactTableSortCol.PNL,
                                    ascending = sortAsc,
                                    accentColor = headerTint
                                ) { onTapHeader(CompactTableSortCol.PNL) }
                            }
                            CompactTableColumn.SOURCE -> {
                                CompactSortHeader(
                                    label = "Source",
                                    modifier = Modifier
                                        .width(sourceColWidth)
                                        .testTag("tv_table_header_source"),
                                    active = effectiveSortCol == CompactTableSortCol.SOURCE,
                                    ascending = sortAsc,
                                    accentColor = headerTint
                                ) { onTapHeader(CompactTableSortCol.SOURCE) }
                            }
                            CompactTableColumn.DETECTED -> {
                                CompactSortHeader(
                                    label = "Detected",
                                    modifier = Modifier
                                        .width(detectedColWidth)
                                        .testTag("tv_table_header_detected"),
                                    active = effectiveSortCol == CompactTableSortCol.DETECTED_AT,
                                    ascending = sortAsc,
                                    accentColor = headerTint
                                ) { onTapHeader(CompactTableSortCol.DETECTED_AT) }
                            }
                            CompactTableColumn.VOL_PCT -> {
                                Box(
                                    modifier = Modifier.width(metricColWidth),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    val isVgActive = effectiveSortCol == CompactTableSortCol.VOL_PCT
                                    val isVgScoreActive = effectiveSortCol == CompactTableSortCol.VG_SCORE
                                    Row(
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { showVgMetricMenu = true }
                                            .padding(horizontal = 2.5.dp, vertical = 4.dp)
                                            .testTag("tv_table_vg_header")
                                    ) {
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = if (isVgScoreActive) "VG" else "VG%",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.5.sp,
                                                    lineHeight = 11.5.sp,
                                                    fontWeight = if (isVgActive || isVgScoreActive) FontWeight.ExtraBold else FontWeight.SemiBold
                                                ),
                                                color = headerTint,
                                                textAlign = TextAlign.End,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                            Text(
                                                text = if (isVgScoreActive) "Score" else selectedVgMetric.tableSubLabel,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    lineHeight = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = headerTint,
                                                textAlign = TextAlign.End,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowDropDown,
                                            contentDescription = "Select Volume Gainer metric",
                                            tint = headerTint,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = showVgMetricMenu,
                                        onDismissRequest = { showVgMetricMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Sort by ${selectedVgMetric.shortLabel} ${if (isVgActive && sortAsc) "↑" else "↓"}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (isVgActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            trailingIcon = {
                                                Icon(
                                                    imageVector = if (isVgActive && sortAsc) {
                                                        Icons.Rounded.ArrowDropUp
                                                    } else {
                                                        Icons.Rounded.ArrowDropDown
                                                    },
                                                    contentDescription = null,
                                                    tint = if (isVgActive) MaterialTheme.colorScheme.primary else marketColors.subtleText
                                                )
                                            },
                                            onClick = {
                                                onTapHeader(CompactTableSortCol.VOL_PCT)
                                                showVgMetricMenu = false
                                            },
                                            modifier = Modifier.testTag("tv_table_vg_sort_action")
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Sort by VG Score (0–100) ${if (isVgScoreActive && sortAsc) "↑" else "↓"}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (isVgScoreActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            trailingIcon = {
                                                Icon(
                                                    imageVector = if (isVgScoreActive && sortAsc) {
                                                        Icons.Rounded.ArrowDropUp
                                                    } else {
                                                        Icons.Rounded.ArrowDropDown
                                                    },
                                                    contentDescription = null,
                                                    tint = if (isVgScoreActive) MaterialTheme.colorScheme.primary else marketColors.subtleText
                                                )
                                            },
                                            onClick = {
                                                onTapHeader(CompactTableSortCol.VG_SCORE)
                                                showVgMetricMenu = false
                                            },
                                            modifier = Modifier.testTag("tv_table_vg_score_sort_action")
                                        )
                                        HorizontalDivider()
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
                                                    onSelectVgMetric(metric)
                                                    sortCol = CompactTableSortCol.VOL_PCT
                                                    sortAsc = false
                                                    showVgMetricMenu = false
                                                },
                                                modifier = Modifier.testTag("tv_table_vg_${metric.name.lowercase(Locale.US)}")
                                            )
                                        }
                                    }
                                }
                            }
                            CompactTableColumn.HIGH_52W -> {
                                CompactSortHeader(
                                    label = "H%",
                                    modifier = Modifier
                                        .width(pctColWidth)
                                        .testTag("tv_table_header_52w_high"),
                                    active = effectiveSortCol == CompactTableSortCol.HIGH_52W_DOWN,
                                    ascending = sortAsc,
                                    accentColor = headerTint
                                ) { onTapHeader(CompactTableSortCol.HIGH_52W_DOWN) }
                            }
                            CompactTableColumn.LOW_52W -> {
                                CompactSortHeader(
                                    label = "L%",
                                    modifier = Modifier
                                        .width(pctColWidth)
                                        .testTag("tv_table_header_52w_low"),
                                    active = effectiveSortCol == CompactTableSortCol.LOW_52W_UP,
                                    ascending = sortAsc,
                                    accentColor = headerTint
                                ) { onTapHeader(CompactTableSortCol.LOW_52W_UP) }
                            }
                            CompactTableColumn.TS -> {
                                Box(
                                    modifier = Modifier.width(tsColWidth),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { showTsTimeframeMenu = true }
                                            .padding(horizontal = 2.dp, vertical = 4.dp)
                                            .testTag("tv_table_ts_header")
                                    ) {
                                        Text(
                                            text = "TS(${selectedTsTimeframe.compactTableLabel()})",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = headerTint,
                                            textAlign = TextAlign.End,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowDropDown,
                                            contentDescription = "Select TS timeframe",
                                            tint = headerTint,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = showTsTimeframeMenu,
                                        onDismissRequest = { showTsTimeframeMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Sort by TS (${selectedTsTimeframe.compactTableLabel()}) ${if (effectiveSortCol == CompactTableSortCol.TS && sortAsc) "↑" else "↓"}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (effectiveSortCol == CompactTableSortCol.TS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            trailingIcon = {
                                                Icon(
                                                    imageVector = if (effectiveSortCol == CompactTableSortCol.TS && sortAsc) {
                                                        Icons.Rounded.ArrowDropUp
                                                    } else {
                                                        Icons.Rounded.ArrowDropDown
                                                    },
                                                    contentDescription = null,
                                                    tint = if (effectiveSortCol == CompactTableSortCol.TS) MaterialTheme.colorScheme.primary else marketColors.subtleText
                                                )
                                            },
                                            onClick = {
                                                onTapHeader(CompactTableSortCol.TS)
                                                showTsTimeframeMenu = false
                                            },
                                            modifier = Modifier.testTag("tv_table_ts_sort_action")
                                        )
                                        HorizontalDivider()
                                        ChartTimeframe.entries.forEach { tf ->
                                            val isSelected = tf == selectedTsTimeframe
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "TS (${tf.compactTableLabel()})",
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
                                                    onSelectTsTimeframe(tf)
                                                    showTsTimeframeMenu = false
                                                },
                                                modifier = Modifier.testTag("tv_table_ts_tf_${tf.compactTableLabel().lowercase(Locale.US)}")
                                            )
                                        }
                                    }
                                }
                            }
                            CompactTableColumn.FS -> {
                                SubMetricHeaderDropdown(
                                    headerLabel = selectedFsMetric.shortLabel,
                                    active = effectiveSortCol == CompactTableSortCol.FS,
                                    ascending = sortAsc,
                                    accentColor = headerTint,
                                    entries = FsSubMetric.entries,
                                    selectedEntry = selectedFsMetric,
                                    menuLabelOf = { it.menuLabel },
                                    testTagPrefix = "tv_table_fs",
                                    modifier = Modifier.width(subMetricColWidth),
                                    onToggleSort = { onTapHeader(CompactTableSortCol.FS) },
                                    onSelectEntry = { m ->
                                        onSelectFsMetric(m)
                                        sortCol = CompactTableSortCol.FS
                                        sortAsc = false
                                    }
                                )
                            }
                            CompactTableColumn.RS -> {
                                SubMetricHeaderDropdown(
                                    headerLabel = selectedRsMetric.shortLabel,
                                    active = effectiveSortCol == CompactTableSortCol.RS,
                                    ascending = sortAsc,
                                    accentColor = headerTint,
                                    entries = RsSubMetric.entries,
                                    selectedEntry = selectedRsMetric,
                                    menuLabelOf = { it.menuLabel },
                                    testTagPrefix = "tv_table_rs",
                                    modifier = Modifier.width(subMetricColWidth),
                                    onToggleSort = { onTapHeader(CompactTableSortCol.RS) },
                                    onSelectEntry = { m ->
                                        onSelectRsMetric(m)
                                        sortCol = CompactTableSortCol.RS
                                        sortAsc = false
                                    }
                                )
                            }
                            CompactTableColumn.RET_3Y -> {
                                Box(
                                    modifier = Modifier.width(ret3yColWidth),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { showReturnPeriodMenu = true }
                                            .padding(horizontal = 2.dp, vertical = 4.dp)
                                            .testTag("tv_table_header_ret_3y")
                                    ) {
                                        Text(
                                            text = selectedReturnPeriod.label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = headerTint,
                                            textAlign = TextAlign.End,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowDropDown,
                                            contentDescription = "Select return period",
                                            tint = headerTint,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = showReturnPeriodMenu,
                                        onDismissRequest = { showReturnPeriodMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Sort by ${selectedReturnPeriod.label} ${if (effectiveSortCol == CompactTableSortCol.RET_3Y && sortAsc) "↑" else "↓"}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (effectiveSortCol == CompactTableSortCol.RET_3Y) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            trailingIcon = {
                                                Icon(
                                                    imageVector = if (effectiveSortCol == CompactTableSortCol.RET_3Y && sortAsc) {
                                                        Icons.Rounded.ArrowDropUp
                                                    } else {
                                                        Icons.Rounded.ArrowDropDown
                                                    },
                                                    contentDescription = null,
                                                    tint = if (effectiveSortCol == CompactTableSortCol.RET_3Y) MaterialTheme.colorScheme.primary else marketColors.subtleText
                                                )
                                            },
                                            onClick = {
                                                onTapHeader(CompactTableSortCol.RET_3Y)
                                                showReturnPeriodMenu = false
                                            },
                                            modifier = Modifier.testTag("tv_table_ret_period_sort_action")
                                        )
                                        HorizontalDivider()
                                        TableReturnPeriod.entries.forEach { period ->
                                            val isSelected = period == selectedReturnPeriod
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = period.label,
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
                                                    onSelectReturnPeriod(period)
                                                    sortCol = CompactTableSortCol.RET_3Y
                                                    sortAsc = false
                                                    showReturnPeriodMenu = false
                                                },
                                                modifier = Modifier.testTag("tv_table_ret_period_${period.name.lowercase(Locale.US)}")
                                            )
                                        }
                                    }
                                }
                            }
                            CompactTableColumn.F_PCT -> {
                                CompactSortHeader("F%", Modifier.width(pctColWidth), effectiveSortCol == CompactTableSortCol.F_PCT, sortAsc, accentColor = headerTint) { onTapHeader(CompactTableSortCol.F_PCT) }
                            }
                            CompactTableColumn.SS -> {
                                SubMetricHeaderDropdown(
                                    headerLabel = selectedSsMetric.shortLabel,
                                    active = effectiveSortCol == CompactTableSortCol.SS,
                                    ascending = sortAsc,
                                    accentColor = headerTint,
                                    entries = SsSubMetric.entries,
                                    selectedEntry = selectedSsMetric,
                                    menuLabelOf = { it.menuLabel },
                                    testTagPrefix = "tv_table_ss",
                                    modifier = Modifier.width(subMetricColWidth),
                                    onToggleSort = { onTapHeader(CompactTableSortCol.SS) },
                                    onSelectEntry = { m ->
                                        onSelectSsMetric(m)
                                        sortCol = CompactTableSortCol.SS
                                        sortAsc = false
                                    }
                                )
                            }
                            CompactTableColumn.MS -> {
                                SubMetricHeaderDropdown(
                                    headerLabel = selectedMsMetric.shortLabel,
                                    active = effectiveSortCol == CompactTableSortCol.MS,
                                    ascending = sortAsc,
                                    accentColor = headerTint,
                                    entries = MsSubMetric.entries,
                                    selectedEntry = selectedMsMetric,
                                    menuLabelOf = { it.menuLabel },
                                    testTagPrefix = "tv_table_ms",
                                    modifier = Modifier.width(subMetricColWidth),
                                    onToggleSort = { onTapHeader(CompactTableSortCol.MS) },
                                    onSelectEntry = { m ->
                                        onSelectMsMetric(m)
                                        sortCol = CompactTableSortCol.MS
                                        sortAsc = false
                                    }
                                )
                            }
                            CompactTableColumn.MAS -> {
                                CompactSortHeader("MAS", Modifier.width(scoreColWidth).testTag("tv_table_header_mas"), effectiveSortCol == CompactTableSortCol.MAS, sortAsc, accentColor = headerTint) { onTapHeader(CompactTableSortCol.MAS) }
                            }
                            CompactTableColumn.TOTAL -> {
                                CompactSortHeader("OSS", Modifier.width(scoreColWidth).testTag("tv_table_header_total"), effectiveSortCol == CompactTableSortCol.TOTAL, sortAsc, accentColor = headerTint) { onTapHeader(CompactTableSortCol.TOTAL) }
                            }
                            CompactTableColumn.VG -> {
                                Box(
                                    modifier = Modifier.width(tsColWidth),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { showVgTimeframeMenu = true }
                                            .padding(horizontal = 2.dp, vertical = 4.dp)
                                            .testTag("tv_table_vg_tf_header")
                                    ) {
                                        Text(
                                            text = "MVG(${selectedVgTimeframe.dropdownLabel})",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = headerTint,
                                            textAlign = TextAlign.End,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowDropDown,
                                            contentDescription = "Select MVG timeframe",
                                            tint = headerTint,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = showVgTimeframeMenu,
                                        onDismissRequest = { showVgTimeframeMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Sort by MVG (${selectedVgTimeframe.dropdownLabel}) ${if (effectiveSortCol == CompactTableSortCol.VG && sortAsc) "↑" else "↓"}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (effectiveSortCol == CompactTableSortCol.VG) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            trailingIcon = {
                                                Icon(
                                                    imageVector = if (effectiveSortCol == CompactTableSortCol.VG && sortAsc) {
                                                        Icons.Rounded.ArrowDropUp
                                                    } else {
                                                        Icons.Rounded.ArrowDropDown
                                                    },
                                                    contentDescription = null,
                                                    tint = if (effectiveSortCol == CompactTableSortCol.VG) MaterialTheme.colorScheme.primary else marketColors.subtleText
                                                )
                                            },
                                            onClick = {
                                                onTapHeader(CompactTableSortCol.VG)
                                                showVgTimeframeMenu = false
                                            },
                                            modifier = Modifier.testTag("tv_table_vg_tf_sort_action")
                                        )
                                        HorizontalDivider()
                                        VgTimeframe.entries.forEach { tf ->
                                            val isSelected = tf == selectedVgTimeframe
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "MVG (${tf.dropdownLabel})",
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
                                                    onSelectVgTimeframe(tf)
                                                    sortCol = CompactTableSortCol.VG
                                                    sortAsc = false
                                                    showVgTimeframeMenu = false
                                                },
                                                modifier = Modifier.testTag("tv_table_vg_tf_${tf.dropdownLabel.lowercase(Locale.US)}")
                                            )
                                        }
                                    }
                                }
                            }
                            CompactTableColumn.AR -> {
                                CompactSortHeader(
                                    label = "AR",
                                    modifier = Modifier
                                        .width(arColWidth)
                                        .testTag("tv_table_header_ar"),
                                    active = effectiveSortCol == CompactTableSortCol.AR,
                                    ascending = sortAsc,
                                    accentColor = headerTint
                                ) { onTapHeader(CompactTableSortCol.AR) }
                            }
                            CompactTableColumn.LEADERSHIP -> {
                                Box(
                                    modifier = Modifier
                                        .width(ssaColWidth)
                                        .padding(horizontal = 3.dp, vertical = 4.dp)
                                        .testTag("tv_table_header_ssa"),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Text(
                                        text = "SSA",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = headerTint,
                                        textAlign = TextAlign.End,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            CompactTableColumn.ATTRIBUTES -> Unit
                        }
                    }
                    IconButton(
                        onClick = { showColumnPicker = true },
                        modifier = Modifier.testTag("tv_table_add_col_button")
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier.size(22.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Add or customize columns",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showSymbolSearch,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, marketColors.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tv_table_symbol_search_bar_$tabKey")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(15.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (symbolSearchQuery.isEmpty()) {
                            Text(
                                text = "Filter symbol or company...",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = marketColors.subtleText,
                                maxLines = 1
                            )
                        }
                        BasicTextField(
                            value = symbolSearchQuery,
                            onValueChange = { symbolSearchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tv_table_symbol_search_input_$tabKey")
                        )
                    }
                    if (symbolSearchQuery.isNotEmpty()) {
                        Text(
                            text = "${sortedItems.size}",
                            style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = marketColors.subtleText
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                if (symbolSearchQuery.isNotEmpty()) {
                                    symbolSearchQuery = ""
                                } else {
                                    showSymbolSearch = false
                                }
                            }
                            .testTag("tv_table_symbol_search_close_$tabKey")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear or close search",
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        val scoreTextStyle = remember {
            TabularPriceStyle.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum"
            )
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
                val volPct = item.vgChangePctFor(selectedVgMetric, vgMap)
                val volColor = when {
                    volPct == null -> marketColors.subtleText
                    volPct >= 50.0 -> marketColors.strongGain
                    volPct > 0.0 -> marketColors.gain
                    volPct < 0.0 -> marketColors.loss
                    else -> marketColors.subtleText
                }
                val down52Pct = item.downFrom52WHighPct?.takeIf { it.isFinite() }
                val down52Color = if (down52Pct != null && down52Pct > 5.0) {
                    marketColors.gain
                } else {
                    marketColors.subtleText
                }
                val up52Pct = item.upFrom52WLowPct?.takeIf { it.isFinite() }
                val up52Color = if (up52Pct != null && up52Pct > 15.0) {
                    marketColors.gain
                } else {
                    marketColors.subtleText
                }
                val tsScore = item.tsScoreFor(selectedTsTimeframe, hubScores)
                val tsRating = item.tsRatingFor(selectedTsTimeframe, hubScores)
                val (tsFg, tsBg) = scoreColors(tsRating, marketColors)
                val isPopoverOpen = popoverStockSymbol == item.symbol

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .combinedClickable(
                            onClick = { onStockClick(item.symbol) },
                            onLongClick = if (hasRowActions) {
                                { contextMenuStock = item }
                            } else null
                        )
                        .background(MaterialTheme.colorScheme.surface)
                        .testTag("tv_table_row_${item.ticker}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .width(symbolColWidth)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(start = 4.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 2.dp, end = 2.dp, top = 3.dp, bottom = 3.dp)
                        ) {
                            Text(
                                text = item.ticker,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 11.5.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.exchange,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    lineHeight = 10.sp
                                ),
                                color = marketColors.subtleText,
                                maxLines = 1
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.width(22.dp)
                        ) {
                            if (hasRowActions) {
                                val normSymForBm = item.symbol.trim().uppercase(Locale.US)
                                val isBookmarked = normSymForBm in normalizedWatchlist ||
                                    item.ticker.trim().uppercase(Locale.US) in normalizedWatchlist
                                val isMenuOpen = contextMenuStock?.symbol == item.symbol
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { contextMenuStock = item }
                                        .testTag("tv_table_more_${item.ticker}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Actions for ${item.ticker}",
                                        tint = if (isMenuOpen) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            marketColors.subtleText.copy(alpha = 0.85f)
                                        },
                                        modifier = Modifier.size(13.5.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = isMenuOpen,
                                    onDismissRequest = { contextMenuStock = null },
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(10.dp),
                                    shadowElevation = 6.dp,
                                    border = BorderStroke(0.75.dp, marketColors.cardBorder)
                                ) {
                                    if (onToggleWatchlist != null) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (isBookmarked) "Remove from Watchlist" else "Add to Watchlist",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                                    contentDescription = null,
                                                    tint = if (isBookmarked) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            onClick = {
                                                contextMenuStock = null
                                                onToggleWatchlist(item.symbol)
                                            },
                                            modifier = Modifier.testTag("tv_table_bookmark_${item.ticker}")
                                        )
                                    }
                                    if (onAnalyzeClick != null) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "AI Analysis",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.AutoAwesome,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            onClick = {
                                                contextMenuStock = null
                                                onAnalyzeClick(item.symbol)
                                            },
                                            modifier = Modifier.testTag("tv_table_analyze_btn_${item.ticker}")
                                        )
                                    }
                                    if (onDeleteStock != null) {
                                        if (onToggleWatchlist != null || onAnalyzeClick != null) {
                                            HorizontalDivider(
                                                thickness = 0.5.dp,
                                                color = marketColors.cardBorder.copy(alpha = 0.6f)
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Delete / Remove",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            onClick = {
                                                contextMenuStock = null
                                                onDeleteStock(item.symbol)
                                            },
                                            modifier = Modifier.testTag("tv_table_delete_${item.ticker}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(dividerColor)
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clipToBounds()
                            .horizontalScroll(horizontalScrollState)
                            .padding(start = 2.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val rowScores = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
                        val rowFs = rowScores?.fsScore ?: item.fs
                        val rowRs = if (rowScores != null) rowScores.rsScore else item.rs
                        val rowRetSelected = item.returnPctFor(selectedReturnPeriod, rowScores)
                        val rowFPct = if (rowScores != null) rowScores.ssSummary.pdfQoqPct?.takeIf { it.isFinite() } else item.fPct
                        val rowSs = if (rowScores != null) rowScores.ssScore else item.ss
                        val rowMs = if (rowScores != null) rowScores.msScore else item.ms
                        val rowMas = if (rowScores != null) rowScores.masScore else item.mas
                        val rowTotal = if (rowScores != null) rowScores.totalScore else item.total
                        visibleOrderedColumns.forEach { col ->
                            when (col) {
                                CompactTableColumn.CHG_1D -> {
                                    val dayText = remember(item.changePct) { Formatters.formatSignedPercent(item.changePct) }
                                    CompactValueCell(
                                        text = dayText,
                                        color = dayColor,
                                        modifier = Modifier.width(pctColWidth)
                                    )
                                }
                                CompactTableColumn.PNL -> {
                                    val pnl = item.pnlPct ?: 0.0
                                    val pnlText = remember(pnl) { Formatters.formatSignedPercent(pnl) }
                                    CompactValueCell(
                                        text = pnlText,
                                        color = if (pnl >= 0.0) marketColors.gain else marketColors.loss,
                                        modifier = Modifier.width(pctColWidth)
                                    )
                                }
                                CompactTableColumn.SOURCE -> {
                                    Box(
                                        modifier = Modifier
                                            .width(sourceColWidth)
                                            .padding(horizontal = 3.dp),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        val src = item.sourceScreenerName?.takeIf { it.isNotBlank() }
                                        if (src != null) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                            ) {
                                                Text(
                                                    text = src,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    ),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                                        .testTag("tv_table_source_cell_${item.ticker}")
                                                )
                                            }
                                        } else {
                                            Text(
                                                text = "—",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                color = marketColors.subtleText
                                            )
                                        }
                                    }
                                }
                                CompactTableColumn.DETECTED -> {
                                    val detectedShort = item.detectedAtMillis?.takeIf { it > 0L }?.let { ts ->
                                        if (com.example.util.MarketHoursUtil.isIndianMarketOpen(ts)) {
                                            ScreenerNewStockAlertTracker.formatDetectionTimeIst(ts).removeSuffix(" IST")
                                        } else {
                                            "CLOSED 15:30"
                                        }
                                    } ?: "—"
                                    Text(
                                        text = detectedShort,
                                        style = TabularPriceStyle.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = marketColors.subtleText,
                                        textAlign = TextAlign.End,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .width(detectedColWidth)
                                            .padding(horizontal = 4.dp)
                                            .testTag("tv_table_detected_cell_${item.ticker}")
                                    )
                                }
                                CompactTableColumn.VOL_PCT -> {
                                    if (effectiveSortCol == CompactTableSortCol.VG_SCORE) {
                                        val vgRes = VolumeGainerEngine.resolve(vgMap, item.symbol)?.takeIf { it.hasData }
                                        val vgScoreText = vgRes?.vgScore?.toString() ?: "—"
                                        val vgScoreColor = when {
                                            vgRes == null -> marketColors.subtleText
                                            vgRes.vgScore >= 80 -> marketColors.strongGain
                                            vgRes.vgScore >= 60 -> marketColors.gain
                                            vgRes.vgScore >= 40 -> marketColors.signalAmber
                                            else -> marketColors.loss
                                        }
                                        CompactValueCell(
                                            text = vgScoreText,
                                            color = vgScoreColor,
                                            modifier = Modifier
                                                .width(metricColWidth)
                                                .testTag("tv_table_vg_cell_${item.ticker}")
                                        )
                                    } else {
                                        CompactValueCell(
                                            text = VolumeGainerEngine.formatCompactPercent(volPct),
                                            color = volColor,
                                            modifier = Modifier
                                                .width(metricColWidth)
                                                .testTag("tv_table_vg_cell_${item.ticker}")
                                        )
                                    }
                                }
                                CompactTableColumn.HIGH_52W -> {
                                    CompactValueCell(
                                        text = formatCompact52WDownPercent(down52Pct),
                                        color = down52Color,
                                        modifier = Modifier
                                            .width(pctColWidth)
                                            .testTag("tv_table_52w_high_cell_${item.ticker}")
                                    )
                                }
                                CompactTableColumn.LOW_52W -> {
                                    CompactValueCell(
                                        text = formatCompact52WUpPercent(up52Pct),
                                        color = up52Color,
                                        modifier = Modifier
                                            .width(pctColWidth)
                                            .testTag("tv_table_52w_low_cell_${item.ticker}")
                                    )
                                }
                                CompactTableColumn.TS -> {
                                    Box(
                                        modifier = Modifier
                                            .width(tsColWidth)
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { popoverStockSymbol = item.symbol }
                                            .padding(horizontal = 2.dp, vertical = 4.dp)
                                            .testTag("tv_table_ts_cell_${item.ticker}"),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = tsBg
                                        ) {
                                            Text(
                                                text = "$tsScore ${tsRating.shortCode}",
                                                style = TabularPriceStyle.copy(
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                color = tsFg,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Clip,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.5.dp)
                                            )
                                        }

                                        if (isPopoverOpen) {
                                            TableMultiTimeframeTsPopover(
                                                expanded = true,
                                                item = item,
                                                selectedTimeframe = selectedTsTimeframe,
                                                hubScores = hubScores,
                                                onSelectTimeframe = { tf ->
                                                    onSelectTsTimeframe(tf)
                                                    popoverStockSymbol = null
                                                },
                                                onOpenChart = {
                                                    popoverStockSymbol = null
                                                    onStockClick(item.symbol)
                                                },
                                                onDismiss = { popoverStockSymbol = null }
                                            )
                                        }
                                    }
                                }
                                CompactTableColumn.FS -> {
                                    val fsVal = resolveFsSubMetricValue(
                                        metric = selectedFsMetric,
                                        scores = rowScores,
                                        fallbackFs = rowFs,
                                        fallbackRoe = item.roePct,
                                        fallbackRoce = item.rocePct,
                                        fallbackPe = item.peRatio,
                                        fallbackPb = item.pbRatio,
                                        fallbackDebtEq = item.debtToEquity,
                                        fallbackSalesGrowth = item.salesGrowthPct,
                                        fallbackProfitGrowth = item.profitGrowthPct ?: item.growthPct,
                                        fallbackMarketCapCr = item.marketCapCr
                                    )
                                    val isFsScore = selectedFsMetric == FsSubMetric.SCORE || selectedFsMetric == FsSubMetric.VAL
                                    val isFsSigned = selectedFsMetric == FsSubMetric.SALES_GROWTH || selectedFsMetric == FsSubMetric.PROFIT_GROWTH
                                    AnimatedCompactScoreText(
                                        valueKey = fsVal,
                                        text = formatFsSubMetric(selectedFsMetric, fsVal),
                                        targetColor = colorForSubMetric(fsVal, isFsScore, isFsSigned, marketColors),
                                        style = scoreTextStyle,
                                        modifier = Modifier
                                            .width(subMetricColWidth)
                                            .padding(horizontal = 2.5.dp)
                                            .testTag("tv_table_fs_cell_${item.ticker}")
                                    )
                                }
                                CompactTableColumn.RS -> {
                                    val rsVal = resolveRsSubMetricValue(
                                        metric = selectedRsMetric,
                                        scores = rowScores,
                                        fallbackRs = rowRs,
                                        fallbackYtd = item.returnYtd,
                                        fallback3Y = item.return3Y,
                                        fallback5Y = item.return5Y
                                    )
                                    val isRsScore = selectedRsMetric == RsSubMetric.SCORE
                                    Box(
                                        modifier = Modifier
                                            .width(subMetricColWidth)
                                            .clickable { rsPopoverSymbol = item.symbol },
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        AnimatedCompactScoreText(
                                            valueKey = rsVal,
                                            text = formatRsSubMetric(selectedRsMetric, rsVal),
                                            targetColor = colorForSubMetric(rsVal, isRsScore, !isRsScore, marketColors),
                                            style = scoreTextStyle,
                                            modifier = Modifier
                                                .padding(horizontal = 2.5.dp, vertical = 4.dp)
                                                .testTag("tv_table_rs_cell_${item.ticker}")
                                        )
                                        if (rsPopoverSymbol == item.symbol) {
                                            val rsSum = rowScores?.rsSummary
                                            DropdownMenu(
                                                expanded = true,
                                                onDismissRequest = { rsPopoverSymbol = null },
                                                modifier = Modifier.width(210.dp)
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "${item.ticker} • RS Breakdown",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                                    )
                                                    HorizontalDivider()
                                                    val periods = listOf(
                                                        "1D" to rsSum?.return1D,
                                                        "1W" to rsSum?.return1W,
                                                        "1M" to rsSum?.return1M,
                                                        "3M" to rsSum?.return3M,
                                                        "6M" to rsSum?.return6M,
                                                        "1Y" to rsSum?.return1Y,
                                                        "3Y" to (rsSum?.return3Y ?: item.return3Y),
                                                        "5Y" to rsSum?.return5Y
                                                    )
                                                    periods.chunked(2).forEach { pair ->
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                        ) {
                                                            pair.forEach { (lbl, v) ->
                                                                val fg = when {
                                                                    v == null || !v.isFinite() -> marketColors.subtleText
                                                                    v >= 0.0 -> marketColors.gain
                                                                    else -> marketColors.loss
                                                                }
                                                                Row(
                                                                    modifier = Modifier.weight(1f),
                                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                                ) {
                                                                    Text(lbl, style = MaterialTheme.typography.labelSmall, color = marketColors.subtleText)
                                                                    Text(
                                                                        text = v?.takeIf { it.isFinite() }?.let { Formatters.formatSignedPercent(it) } ?: "—",
                                                                        style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                                                        color = fg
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
                                CompactTableColumn.RET_3Y -> {
                                    CompactValueCell(
                                        text = rowRetSelected?.let { formatReturnPercent(it) } ?: "—",
                                        color = when {
                                            rowRetSelected == null -> marketColors.subtleText
                                            rowRetSelected >= 0.0 -> marketColors.gain
                                            else -> marketColors.loss
                                        },
                                        modifier = Modifier
                                            .width(ret3yColWidth)
                                            .testTag("tv_table_ret_3y_cell_${item.ticker}")
                                    )
                                }
                                CompactTableColumn.F_PCT -> {
                                    CompactValueCell(
                                        text = rowFPct?.let { Formatters.formatSignedPercent(it) } ?: "—",
                                        color = when {
                                            rowFPct == null -> marketColors.subtleText
                                            rowFPct >= 0.0 -> marketColors.gain
                                            else -> marketColors.loss
                                        },
                                        modifier = Modifier.width(pctColWidth)
                                    )
                                }
                                CompactTableColumn.SS -> {
                                    val ssVal = resolveSsSubMetricValue(
                                        metric = selectedSsMetric,
                                        scores = rowScores,
                                        fallbackSs = rowSs,
                                        fallbackFPct = rowFPct
                                    )
                                    val isSsScore = selectedSsMetric == SsSubMetric.SCORE
                                    val isSsSigned = selectedSsMetric == SsSubMetric.QOQ_CHANGE
                                    Box(
                                        modifier = Modifier
                                            .width(subMetricColWidth)
                                            .clickable { ssPopoverSymbol = item.symbol },
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        AnimatedCompactScoreText(
                                            valueKey = ssVal,
                                            text = formatSsSubMetric(selectedSsMetric, ssVal),
                                            targetColor = colorForSubMetric(ssVal, isSsScore, isSsSigned, marketColors),
                                            style = scoreTextStyle,
                                            modifier = Modifier
                                                .padding(horizontal = 2.5.dp, vertical = 4.dp)
                                                .testTag("tv_table_ss_cell_${item.ticker}")
                                        )
                                        if (ssPopoverSymbol == item.symbol) {
                                            val ssSum = rowScores?.ssSummary
                                            DropdownMenu(
                                                expanded = true,
                                                onDismissRequest = { ssPopoverSymbol = null },
                                                modifier = Modifier.width(216.dp)
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "${item.ticker} • Shareholding QoQ Δ",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                                    )
                                                    HorizontalDivider()
                                                    val rows = listOf(
                                                        Triple("Promoter", ssSum?.promoterLatestPct, ssSum?.promoterQoqPct),
                                                        Triple("FII", ssSum?.fiiLatestPct, ssSum?.fiiQoqPct),
                                                        Triple("DII", ssSum?.diiLatestPct, ssSum?.diiQoqPct),
                                                        Triple("Public", ssSum?.publicLatestPct, ssSum?.publicQoqPct),
                                                        Triple("F% (P+F+D)", ssSum?.pdfLatestPct, ssSum?.pdfQoqPct)
                                                    )
                                                    rows.forEach { (lbl, latest, qoq) ->
                                                        val qColor = when {
                                                            qoq == null || !qoq.isFinite() -> marketColors.subtleText
                                                            qoq > 0.0 -> marketColors.gain
                                                            qoq < 0.0 -> marketColors.loss
                                                            else -> marketColors.subtleText
                                                        }
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween
                                                        ) {
                                                            Text(lbl, style = MaterialTheme.typography.labelSmall, color = marketColors.subtleText)
                                                            Text(
                                                                text = buildString {
                                                                    if (latest != null && latest.isFinite()) {
                                                                        append(String.format(Locale.US, "%.1f%%", latest))
                                                                    } else {
                                                                        append("—")
                                                                    }
                                                                    if (qoq != null && qoq.isFinite()) {
                                                                        append(" (${Formatters.formatSignedPercent(qoq)})")
                                                                    }
                                                                },
                                                                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                                                color = qColor
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                CompactTableColumn.MS -> {
                                    val msVal = resolveMsSubMetricValue(
                                        metric = selectedMsMetric,
                                        scores = rowScores,
                                        fallbackMs = rowMs,
                                        fallbackOpm = item.opmPct,
                                        fallbackNpm = item.npmPct,
                                        fallbackEbitda = item.ebitdaMarginPct,
                                        fallbackMarginDelta = item.marginDeltaPct,
                                        fallbackOpmVsSector = item.opmVsSectorPct
                                    )
                                    val isMsScore = selectedMsMetric == MsSubMetric.SCORE
                                    val isMsSigned = selectedMsMetric == MsSubMetric.MARGIN_DELTA || selectedMsMetric == MsSubMetric.OPM_VS_SECTOR
                                    AnimatedCompactScoreText(
                                        valueKey = msVal,
                                        text = formatMsSubMetric(selectedMsMetric, msVal),
                                        targetColor = colorForSubMetric(msVal, isMsScore, isMsSigned, marketColors),
                                        style = scoreTextStyle,
                                        modifier = Modifier
                                            .width(subMetricColWidth)
                                            .padding(horizontal = 2.5.dp)
                                            .testTag("tv_table_ms_cell_${item.ticker}")
                                    )
                                }
                                CompactTableColumn.MAS -> {
                                    Box(
                                        modifier = Modifier
                                            .width(scoreColWidth)
                                            .clickable { masPopoverSymbol = item.symbol },
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        CompactValueCell(
                                            text = rowMas?.toString() ?: "—",
                                            color = rowMas?.let { compactScoreColor(it, marketColors) } ?: marketColors.subtleText,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp)
                                                .testTag("tv_table_mas_cell_${item.ticker}")
                                        )
                                        if (masPopoverSymbol == item.symbol) {
                                            val align = rowScores?.masAlignment
                                            DropdownMenu(
                                                expanded = true,
                                                onDismissRequest = { masPopoverSymbol = null },
                                                modifier = Modifier.width(205.dp)
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "${item.ticker} • EMA Alignment",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                                    )
                                                    if (align != null) {
                                                        Text(
                                                            text = align.label,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                            color = if (align.isBullishStack) marketColors.strongGain else MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                    HorizontalDivider()
                                                    val checks = listOf(
                                                        "Price > EMA 20" to align?.aboveEma20,
                                                        "Price > EMA 50" to align?.aboveEma50,
                                                        "Price > EMA 200" to align?.aboveEma200,
                                                        "EMA 20 > 50" to align?.ema20Above50,
                                                        "EMA 50 > 200" to align?.ema50Above200
                                                    )
                                                    checks.forEach { (lbl, pass) ->
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween
                                                        ) {
                                                            Text(lbl, style = MaterialTheme.typography.labelSmall, color = marketColors.subtleText)
                                                            Text(
                                                                text = when (pass) {
                                                                    true -> "Yes ✓"
                                                                    false -> "No ✕"
                                                                    null -> "—"
                                                                },
                                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                                color = when (pass) {
                                                                    true -> marketColors.gain
                                                                    false -> marketColors.loss
                                                                    null -> marketColors.subtleText
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                CompactTableColumn.TOTAL -> {
                                    AnimatedCompactScoreText(
                                        valueKey = rowTotal,
                                        text = rowTotal?.toString() ?: "—",
                                        targetColor = rowTotal?.let { compactScoreColor(it, marketColors) } ?: marketColors.subtleText,
                                        style = TabularPriceStyle.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        modifier = Modifier
                                            .width(scoreColWidth)
                                            .padding(horizontal = 2.5.dp)
                                            .testTag("tv_table_total_cell_${item.ticker}")
                                    )
                                }
                                CompactTableColumn.VG -> {
                                    val mvgTf = com.example.domain.indicator.MvgTimeframe.fromLabel(selectedVgTimeframe.key)
                                        ?: com.example.domain.indicator.MvgTimeframe.M15
                                    val mvgRes = com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, item.symbol, mvgTf)
                                    val sc = mvgRes?.score
                                    val isDarkRow = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                    val (fg, bg) = mvgPressureColors(mvgRes?.pressureStatus, marketColors, isDarkRow)
                                    Box(
                                        contentAlignment = Alignment.CenterEnd,
                                        modifier = Modifier
                                            .width(tsColWidth)
                                            .padding(horizontal = 2.dp)
                                            .testTag("tv_table_vg_cell_${item.ticker}")
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = bg
                                        ) {
                                            Text(
                                                text = com.example.data.repository.MasterVolumeGainerHub.formatScore(sc),
                                                style = TabularPriceStyle.copy(
                                                    fontSize = 10.5.sp,
                                                    fontWeight = if (sc != null) FontWeight.Bold else FontWeight.Normal,
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                color = fg,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                CompactTableColumn.AR -> {
                                    val normArSym = item.symbol.trim().uppercase(Locale.US)
                                    val externalSnap = AnalystRatingHub.resolve(analystRatings, item.symbol)
                                    val effectiveSnap = externalSnap ?: if (isPortfolio) {
                                        val u = com.example.domain.indicator.UnifiedScoreEngine.resolve(unifiedMap, item.symbol)
                                        val ts1d = TechnicalScoreHub.resolve(hubScores, item.symbol, ChartTimeframe.D1)?.score
                                            ?: u?.tsScore ?: item.ts
                                        AnalystRatingHub.estimateFromScores(
                                            symbol = item.symbol,
                                            ossScore = u?.ossScore ?: u?.totalScore ?: item.total,
                                            ts1dScore = ts1d
                                        )
                                    } else null
                                    AnalystRatingBadgeCell(
                                        ticker = item.ticker,
                                        snapshot = effectiveSnap,
                                        livePrice = item.ltp.takeIf { it.isFinite() && it > 0.0 },
                                        isRefreshing = normArSym in refreshingArSymbols,
                                        onRefreshRequested = {
                                            tableScope.launch(Dispatchers.IO) {
                                                runCatching {
                                                    com.example.GrowApplication.from(context)?.enrichmentRepository
                                                        ?.fetchLiveAnalystRating(item.symbol, forceRefresh = true)
                                                }
                                            }
                                        },
                                        modifier = Modifier.width(arColWidth)
                                    )
                                }
                                CompactTableColumn.LEADERSHIP -> {
                                    val normSymLead = item.symbol.trim().uppercase(Locale.US)
                                    val resolvedTags = (
                                        StockAttributeEngine.resolveCachedTags(normSymLead).orEmpty() +
                                            attributeTagsBySymbol[normSymLead].orEmpty() +
                                            item.attributes
                                        ).distinct()
                                    val leadLabel = StockAttributeEngine.resolveLeadershipLabel(item.symbol, item.sector)
                                    val displayBadges = buildList {
                                        if (leadLabel != "N/A") add(leadLabel)
                                        resolvedTags.forEach { tag ->
                                            if (size < 2 && tag != "Sector Leader" && tag != "Industry Leader" &&
                                                tag != "Sector Top 3" && tag != "Industry Top 3" &&
                                                tag != "Sector Momentum Leader" && tag != "Industry Momentum Leader"
                                            ) {
                                                add(tag)
                                            }
                                        }
                                    }.ifEmpty {
                                        resolvedTags.take(2)
                                    }
                                    val isDarkRow = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                    Box(
                                        contentAlignment = Alignment.CenterEnd,
                                        modifier = Modifier
                                            .width(ssaColWidth)
                                            .padding(horizontal = 2.dp)
                                            .testTag("tv_table_ssa_cell_${item.ticker}")
                                    ) {
                                        if (displayBadges.isEmpty()) {
                                            Text(
                                                text = "—",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                                color = marketColors.subtleText,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                            )
                                        } else {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                displayBadges.take(2).forEach { badge ->
                                                    val isGold = badge.contains("#1") || badge == "Sector Leader" || badge == "Industry Leader"
                                                    val fg = when {
                                                        isGold -> if (isDarkRow) Color(0xFFFBBF24) else Color(0xFFB45309)
                                                        else -> marketColors.gain
                                                    }
                                                    val bg = when {
                                                        isGold -> fg.copy(alpha = 0.16f)
                                                        else -> marketColors.gain.copy(alpha = 0.13f)
                                                    }
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = bg
                                                    ) {
                                                        Text(
                                                            text = badge,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontSize = 8.5.sp,
                                                                lineHeight = 10.sp,
                                                                fontWeight = FontWeight.Bold
                                                            ),
                                                            color = fg,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.5.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                CompactTableColumn.ATTRIBUTES -> Unit
                            }
                        }
                        Spacer(modifier = Modifier.width(48.dp))
                    }
                }
                }
                HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.45f))
            }
        }
    }

    if (showColumnPicker) {
        CustomizeColumnsBottomSheet(
            tableKey = tabKey,
            applicableColumns = applicableColumns,
            hiddenColumns = hiddenColumns,
            isCustomOrder = isCustomOrder,
            onToggleColumn = { col, visible, applyToAll ->
                TableColumnPreferences.setColumnVisible(context, col, visible, tabKey, applyToAll)
            },
            onSwapColumns = { col, target, applyToAll ->
                TableColumnPreferences.swapColumns(context, col, target, tabKey, applyToAll)
            },
            onReset = { applyToAll ->
                TableColumnPreferences.resetAll(context, tabKey, applyToAll)
            },
            onDismiss = { showColumnPicker = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VgMtfFilterDialog(
    initialTimeframe: VgTimeframe,
    initialMin: Int?,
    initialMax: Int?,
    onApply: (VgTimeframe, Int?, Int?) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTf by remember(initialTimeframe) { mutableStateOf(initialTimeframe) }
    var minText by remember(initialMin) { mutableStateOf(initialMin?.toString() ?: "") }
    var maxText by remember(initialMax) { mutableStateOf(initialMax?.toString() ?: "") }
    val marketColors = LocalMarketColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "MVG Score Filter",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vg_mtf_filter_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Select Timeframe",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = marketColors.subtleText
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VgTimeframe.entries.forEach { tf ->
                        FilterChip(
                            selected = selectedTf == tf,
                            onClick = { selectedTf = tf },
                            label = {
                                Text(
                                    text = tf.shortLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            },
                            modifier = Modifier.testTag("vg_filter_tf_${tf.shortLabel.lowercase(Locale.US)}")
                        )
                    }
                }
                Text(
                    text = "Quick Thresholds",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = marketColors.subtleText
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(45, 60, 75).forEach { threshold ->
                        val isPreset = minText == threshold.toString() && maxText.isBlank()
                        FilterChip(
                            selected = isPreset,
                            onClick = {
                                minText = threshold.toString()
                                maxText = ""
                            },
                            label = {
                                Text(
                                    text = "≥ $threshold",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.testTag("vg_filter_preset_$threshold")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = minText,
                        onValueChange = { raw ->
                            minText = raw.filter { it.isDigit() }.take(3)
                        },
                        label = { Text("Min (0–100)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vg_filter_min_input")
                    )
                    OutlinedTextField(
                        value = maxText,
                        onValueChange = { raw ->
                            maxText = raw.filter { it.isDigit() }.take(3)
                        },
                        label = { Text("Max (0–100)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vg_filter_max_input")
                    )
                }
                Text(
                    text = "Stocks missing cached ${selectedTf.shortLabel} data are excluded while a filter is active.",
                    style = MaterialTheme.typography.labelSmall,
                    color = marketColors.subtleText
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedMin = minText.toIntOrNull()?.coerceIn(0, 100)
                    val parsedMax = maxText.toIntOrNull()?.coerceIn(0, 100)
                    val (safeMin, safeMax) = if (parsedMin != null && parsedMax != null && parsedMin > parsedMax) {
                        parsedMax to parsedMin
                    } else {
                        parsedMin to parsedMax
                    }
                    onApply(selectedTf, safeMin, safeMax)
                },
                modifier = Modifier.testTag("vg_filter_apply_button")
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onClear,
                    modifier = Modifier.testTag("vg_filter_clear_button")
                ) {
                    Text("Clear")
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("vg_filter_cancel_button")
                ) {
                    Text("Cancel")
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomizeColumnsBottomSheet(
    tableKey: String,
    applicableColumns: List<CompactTableColumn>,
    hiddenColumns: Set<CompactTableColumn>,
    isCustomOrder: Boolean,
    onToggleColumn: (CompactTableColumn, Boolean, Boolean) -> Unit,
    onSwapColumns: (CompactTableColumn, CompactTableColumn, Boolean) -> Unit,
    onReset: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    pinnedLabel: String = "Symbol",
    vgFilterSummary: String? = null,
    onOpenVgFilter: (() -> Unit)? = null
) {
    val marketColors = LocalMarketColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var applyToAll by rememberSaveable("customize_cols_scope_$tableKey") { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val visibleCount = applicableColumns.count { it !in hiddenColumns }
    val trimmedQuery = searchQuery.trim().lowercase(Locale.US)
    val filteredIndexed = remember(applicableColumns, trimmedQuery) {
        applicableColumns.mapIndexed { idx, col -> idx to col }.filter { (_, col) ->
            trimmedQuery.isEmpty() ||
                col.label.lowercase(Locale.US).contains(trimmedQuery) ||
                col.shortDescription.lowercase(Locale.US).contains(trimmedQuery) ||
                col.group.label.lowercase(Locale.US).contains(trimmedQuery)
        }
    }
    val groupedFiltered = remember(filteredIndexed) {
        CompactTableColumnGroup.entries.mapNotNull { group ->
            val rows = filteredIndexed.filter { it.second.group == group }
            if (rows.isEmpty()) null else group to rows
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
                .testTag("tv_table_columns_dialog")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Add & Customize Columns",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$visibleCount / ${applicableColumns.size} shown • Toggle or reorder with ↑ / ↓",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText
                    )
                }
                TextButton(
                    onClick = { onReset(applyToAll) },
                    enabled = hiddenColumns.isNotEmpty() || isCustomOrder,
                    modifier = Modifier.testTag("tv_table_columns_show_all")
                ) {
                    Text("Reset to Default", fontSize = 11.5.sp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search columns (e.g., AR, VG, ROE, Margin…)", fontSize = 12.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = marketColors.subtleText
                    )
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tv_cols_search_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !applyToAll,
                    onClick = { applyToAll = false },
                    label = {
                        Text(
                            text = "This Table Only",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tv_cols_scope_this")
                )
                FilterChip(
                    selected = applyToAll,
                    onClick = { applyToAll = true },
                    label = {
                        Text(
                            text = "Apply to All Tables",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tv_cols_scope_all")
                )
            }

            if (onOpenVgFilter != null) {
                Spacer(modifier = Modifier.height(6.dp))
                FilterChip(
                    selected = vgFilterSummary != null,
                    onClick = onOpenVgFilter,
                    label = {
                        Text(
                            text = vgFilterSummary ?: "Filter by MVG Score (1m–W)",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tv_cols_open_vg_filter")
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (trimmedQuery.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 42.dp)
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = pinnedLabel,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Always pinned",
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.subtleText
                        )
                    }
                    HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.6f))
                }

                if (groupedFiltered.isEmpty()) {
                    Text(
                        text = "No columns match \"$searchQuery\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        textAlign = TextAlign.Center
                    )
                } else {
                    groupedFiltered.forEach { (group, rows) ->
                        Text(
                            text = group.label.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 4.dp, start = 4.dp)
                        )
                        rows.forEach { (index, col) ->
                            val isVisible = col !in hiddenColumns
                            val canMoveUp = index > 0
                            val canMoveDown = index < applicableColumns.lastIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .clickable { onToggleColumn(col, !isVisible, applyToAll) }
                                    .testTag("tv_table_col_toggle_${col.name.lowercase(Locale.US)}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isVisible,
                                    onCheckedChange = { checked -> onToggleColumn(col, checked, applyToAll) }
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 4.dp)
                                ) {
                                    Text(
                                        text = "${index + 1}. ${col.label}",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isVisible) FontWeight.SemiBold else FontWeight.Normal,
                                            fontSize = 13.sp
                                        ),
                                        color = if (isVisible) MaterialTheme.colorScheme.onSurface else marketColors.subtleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = col.shortDescription,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = marketColors.subtleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (canMoveUp) onSwapColumns(col, applicableColumns[index - 1], applyToAll)
                                    },
                                    enabled = canMoveUp,
                                    modifier = Modifier.testTag("tv_table_col_up_${col.name.lowercase(Locale.US)}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDropUp,
                                        contentDescription = "Move ${col.label} up",
                                        tint = if (canMoveUp) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            marketColors.subtleText.copy(alpha = 0.35f)
                                        },
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (canMoveDown) onSwapColumns(col, applicableColumns[index + 1], applyToAll)
                                    },
                                    enabled = canMoveDown,
                                    modifier = Modifier.testTag("tv_table_col_down_${col.name.lowercase(Locale.US)}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDropDown,
                                        contentDescription = "Move ${col.label} down",
                                        tint = if (canMoveDown) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            marketColors.subtleText.copy(alpha = 0.35f)
                                        },
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder.copy(alpha = 0.3f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TableMultiTimeframeTsPopover(
    expanded: Boolean,
    item: MultiModeStockItem,
    selectedTimeframe: ChartTimeframe,
    hubScores: Map<String, TechnicalScoreResult> = emptyMap(),
    onSelectTimeframe: (ChartTimeframe) -> Unit,
    onOpenChart: () -> Unit,
    onDismiss: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val activeRating = item.tsRatingFor(selectedTimeframe, hubScores)
    val (activeFg, _) = scoreColors(activeRating, marketColors)

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .width(252.dp)
            .testTag("tv_table_ts_popover_${item.ticker}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = item.ticker,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = activeRating.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = activeFg,
                        maxLines = 1
                    )
                }
                Text(
                    text = "Chart ›",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = onOpenChart)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }

            val rows = remember { ChartTimeframe.entries.chunked(4) }
            rows.forEach { tfRow ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    tfRow.forEach { tf ->
                        val tfScore = item.tsScoreFor(tf, hubScores)
                        val tfRating = item.tsRatingFor(tf, hubScores)
                        val (fg, bg) = scoreColors(tfRating, marketColors)
                        val isActiveTf = tf == selectedTimeframe
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = bg,
                            border = if (isActiveTf) {
                                BorderStroke(1.25.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                BorderStroke(0.5.dp, marketColors.cardBorder.copy(alpha = 0.45f))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onSelectTimeframe(tf) }
                                .testTag("tv_table_ts_popover_tf_${tf.compactTableLabel().lowercase(Locale.US)}")
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 3.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = tf.compactTableLabel(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.sp,
                                        fontWeight = if (isActiveTf) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (isActiveTf) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                    maxLines = 1
                                )
                                Text(
                                    text = "$tfScore ${tfRating.shortCode}",
                                    style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                    color = fg,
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
}

@Composable
internal fun CompactSortHeader(
    label: String,
    modifier: Modifier,
    active: Boolean,
    ascending: Boolean,
    accentColor: Color? = null,
    onClick: () -> Unit
) {
    val labelColor = accentColor ?: if (active) MaterialTheme.colorScheme.primary else LocalMarketColors.current.subtleText
    Row(
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 2.5.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Bold
            ),
            color = labelColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false
        )
        if (active) {
            Icon(
                imageVector = if (ascending) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = labelColor,
                modifier = Modifier.size(11.dp)
            )
        }
    }
}

@Composable
private fun CompactTwoLineSortHeader(
    topLabel: String,
    bottomLabel: String,
    modifier: Modifier,
    active: Boolean,
    ascending: Boolean,
    accentColor: Color? = null,
    onClick: () -> Unit
) {
    val textColor = accentColor ?: if (active) MaterialTheme.colorScheme.primary else LocalMarketColors.current.subtleText
    Row(
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 2.5.dp, vertical = 4.dp)
    ) {
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = topLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    lineHeight = 11.5.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold
                ),
                color = textColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = bottomLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    lineHeight = 11.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = textColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false
            )
        }
        if (active) {
            Icon(
                imageVector = if (ascending) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(11.dp)
            )
        }
    }
}

@Composable
internal fun CompactValueCell(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = TabularPriceStyle.copy(
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum"
        ),
        color = color,
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = modifier.padding(horizontal = 2.5.dp)
    )
}

internal fun compactScoreColor(score: Int, marketColors: com.example.ui.theme.MarketColors): Color = when {
    score >= 65 -> marketColors.gain
    score >= 45 -> marketColors.signalAmber
    else -> marketColors.loss
}

private data class EmaCrossDetection(
    val signal: EmaCrossSignal?,
    val visibleCrossIndex: Int? = null
)

private data class CachedChartSeries(
    val candles: List<OhlcCandle>,
    val ema20: List<Double?> = emptyList(),
    val ema50: List<Double?> = emptyList(),
    val ema200: List<Double?> = emptyList(),
    val cross20_50: EmaCrossDetection = EmaCrossDetection(null, null),
    val cross50_200: EmaCrossDetection = EmaCrossDetection(null, null),
    val visibleCross20_50List: List<Pair<Int, Boolean>> = emptyList(),
    val supportResistance: SupportResistanceOverlay = SupportResistanceOverlay()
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

private fun detectEmaCross(
    visibleFast: List<Double?>,
    visibleSlow: List<Double?>
): EmaCrossDetection {
    val size = minOf(visibleFast.size, visibleSlow.size)
    if (size < 2) return EmaCrossDetection(null, null)

    var lastCrossIdx: Int? = null
    var lastCrossSignal: EmaCrossSignal? = null
    var prevDiff: Double? = null
    for (i in 0 until size) {
        val f = visibleFast[i]
        val s = visibleSlow[i]
        if (f == null || s == null || !f.isFinite() || !s.isFinite()) continue
        val diff = f - s
        val prev = prevDiff
        if (prev != null) {
            if (prev <= 0.0 && diff > 0.0) {
                lastCrossIdx = i
                lastCrossSignal = EmaCrossSignal.GOLDEN_CROSS
            } else if (prev >= 0.0 && diff < 0.0) {
                lastCrossIdx = i
                lastCrossSignal = EmaCrossSignal.DEATH_CROSS
            }
        }
        prevDiff = diff
    }

    if (lastCrossSignal != null) {
        return EmaCrossDetection(signal = lastCrossSignal, visibleCrossIndex = lastCrossIdx)
    }

    val latestFast = visibleFast.lastOrNull { it != null && it.isFinite() }
    val latestSlow = visibleSlow.lastOrNull { it != null && it.isFinite() }
    if (latestFast == null || latestSlow == null) return EmaCrossDetection(null, null)

    val alignment = if (latestFast >= latestSlow) {
        EmaCrossSignal.GOLDEN_CROSS
    } else {
        EmaCrossSignal.DEATH_CROSS
    }
    return EmaCrossDetection(signal = alignment, visibleCrossIndex = null)
}

private fun detectVisibleCrossovers(
    visibleFast: List<Double?>,
    visibleSlow: List<Double?>,
    maxCount: Int = 3
): List<Pair<Int, Boolean>> {
    val size = minOf(visibleFast.size, visibleSlow.size)
    if (size < 3) return emptyList()
    val out = ArrayList<Pair<Int, Boolean>>(6)
    for (i in 1 until size) {
        val pF = visibleFast[i - 1]
        val pS = visibleSlow[i - 1]
        val cF = visibleFast[i]
        val cS = visibleSlow[i]
        if (pF == null || pS == null || cF == null || cS == null) continue
        if (!pF.isFinite() || !pS.isFinite() || !cF.isFinite() || !cS.isFinite()) continue
        if (pF <= 0.0 || pS <= 0.0 || cF <= 0.0 || cS <= 0.0) continue
        if (pF <= pS && cF > cS) {
            out.add(i to true)
        } else if (pF >= pS && cF < cS) {
            out.add(i to false)
        }
    }
    return out.takeLast(maxCount)
}

private fun buildCachedChartSeries(
    rawCandles: List<OhlcCandle>,
    includeEmaOverlays: Boolean,
    visibleCount: Int = 75,
    symbol: String = "",
    timeframeLabel: String = "",
    referencePrice: Double? = null,
    dailyCandlesForSr: List<OhlcCandle> = emptyList()
): CachedChartSeries {
    val valid = rawCandles.filter {
        it.open.isFinite() && it.high.isFinite() && it.low.isFinite() && it.close.isFinite() && it.high >= it.low
    }
    if (valid.isEmpty()) return CachedChartSeries(emptyList())
    val visibleStart = (valid.size - visibleCount).coerceAtLeast(0)
    val visibleCandles = valid.subList(visibleStart, valid.size)
    val dailyWeeklySr = if (dailyCandlesForSr.size >= 3) {
        SupportResistanceEngine.computeDailyWeekly(
            dailyCandles = dailyCandlesForSr,
            referencePrice = referencePrice ?: valid.lastOrNull()?.close
        )
    } else {
        SupportResistanceOverlay()
    }
    val srOverlay = if (!dailyWeeklySr.isEmpty) {
        dailyWeeklySr
    } else {
        SupportResistanceEngine.computeCached(
            symbol = symbol,
            timeframeLabel = timeframeLabel,
            candles = valid,
            referencePrice = referencePrice,
            lookbackCount = 110
        )
    }
    if (!includeEmaOverlays) {
        return CachedChartSeries(candles = visibleCandles, supportResistance = srOverlay)
    }
    val fullEma20 = computeEmaOverlaySeries(valid, 20)
    val fullEma50 = computeEmaOverlaySeries(valid, 50)
    val fullEma200 = computeEmaOverlaySeries(valid, 200)
    val visEma20 = fullEma20.subList(visibleStart, valid.size)
    val visEma50 = fullEma50.subList(visibleStart, valid.size)
    val visEma200 = fullEma200.subList(visibleStart, valid.size)
    return CachedChartSeries(
        candles = visibleCandles,
        ema20 = visEma20,
        ema50 = visEma50,
        ema200 = visEma200,
        cross20_50 = detectEmaCross(visEma20, visEma50),
        cross50_200 = detectEmaCross(visEma50, visEma200),
        visibleCross20_50List = detectVisibleCrossovers(visEma20, visEma50, maxCount = 3),
        supportResistance = srOverlay
    )
}

/**
 * Mode 2: Edge-to-Edge Live Wide Charts View (`Candle` | `Line` | `Area`, `EMA 20/50` |
 * `EMA 50/200` | `Both`, `S/R`, and `5m` (default), `10m`, `15m`, `30m`).
 * Single-fetch + local resampling: fetches real live `5m` (`range=5d`) OHLCV candles from
 * [MarketRepository] at most once per symbol per IST session ONLY for stocks currently visible
 * in the LazyColumn viewport, then resamples `10m`, `15m`, and `30m` locally in RAM on
 * [Dispatchers.Default] with zero extra network calls. Daily/Weekly S/R levels are derived
 * strictly from already-cached `1D` Room/RAM candles (0 extra network bytes).
 */
enum class ChartViewSortOption(val shortLabel: String, val menuLabel: String) {
    DEFAULT("Default", "Default order"),
    SYMBOL_ASC("A–Z", "Symbol (A–Z)"),
    SYMBOL_DESC("Z–A", "Symbol (Z–A)"),
    CHANGE_DESC("D% ↓", "Day % (High → Low)"),
    CHANGE_ASC("D% ↑", "Day % (Low → High)"),
    TS_DESC("TS ↓", "Tech Score (High → Low)"),
    MVG_DESC("MVG ↓", "MVG Score (High → Low)"),
    OSS_DESC("OSS ↓", "Overall Score (OSS)"),
    FS_DESC("FS ↓", "Fundamental (FS)"),
    RS_DESC("RS ↓", "Return Score (RS)"),
    SS_DESC("SS ↓", "Shareholding (SS)"),
    MS_DESC("MS ↓", "Momentum (MS)")
}

@Composable
fun TradingViewWideChartsList(
    items: List<MultiModeStockItem>,
    marketRepository: MarketRepository?,
    onStockClick: (String) -> Unit,
    showEma50And200: Boolean = true,
    showSupportResistanceToggle: Boolean = true,
    cacheOnly: Boolean = false,
    isPriorityLive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val uniqueItems = remember(items) { items.distinctBy { it.symbol } }
    val listState = rememberLazyListState()
    val allowedIntradayTfs = remember {
        listOf(
            MultiChartTimeframeOption.M5,
            MultiChartTimeframeOption.M10,
            MultiChartTimeframeOption.M15,
            MultiChartTimeframeOption.M30
        )
    }
    var chartType by rememberSaveable { mutableStateOf(MultiChartDrawType.CANDLE) }
    var selectedTf by rememberSaveable("charts_view_tf_v2") { mutableStateOf(MultiChartTimeframeOption.M5) }
    if (selectedTf !in allowedIntradayTfs) {
        selectedTf = MultiChartTimeframeOption.M5
    }
    var emaMode by rememberSaveable { mutableStateOf(MultiChartEmaOverlayMode.EMA_20_50) }
    var showSupportResistance by rememberSaveable("charts_sr_enabled") { mutableStateOf(true) }
    var chartSearchQuery by rememberSaveable("charts_view_search_q") { mutableStateOf("") }
    var isSearchExpanded by rememberSaveable("charts_view_search_open") { mutableStateOf(false) }
    var selectedSort by rememberSaveable("charts_view_sort_opt") { mutableStateOf(ChartViewSortOption.DEFAULT) }
    var showSortMenu by remember { mutableStateOf(false) }

    val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
    val liveQuotes by QuoteHub.sharedLiveQuotes.collectAsStateWithLifecycle()
    val mvgSnapshots by MasterVolumeGainerHub.snapshots.collectAsStateWithLifecycle()
    val activeMvgTf by MasterVolumeGainerHub.globalTimeframe.collectAsStateWithLifecycle()
    val unifiedScores by UnifiedScoreEngine.scores.collectAsStateWithLifecycle()

    val displayedItems by produceState(
        initialValue = uniqueItems,
        uniqueItems,
        chartSearchQuery,
        selectedSort,
        selectedTf,
        liveQuotes,
        hubScores,
        mvgSnapshots,
        activeMvgTf,
        unifiedScores
    ) {
        value = withContext(Dispatchers.Default) {
            val trimmed = chartSearchQuery.trim()
            val filtered = if (trimmed.isEmpty()) {
                uniqueItems
            } else {
                val needle = trimmed.lowercase(Locale.US)
                uniqueItems.filter { item ->
                    item.symbol.lowercase(Locale.US).contains(needle) ||
                        item.ticker.lowercase(Locale.US).contains(needle) ||
                        item.companyName.lowercase(Locale.US).contains(needle)
                }
            }
            when (selectedSort) {
                ChartViewSortOption.DEFAULT -> filtered
                ChartViewSortOption.SYMBOL_ASC -> filtered.sortedBy { it.ticker.uppercase(Locale.US) }
                ChartViewSortOption.SYMBOL_DESC -> filtered.sortedByDescending { it.ticker.uppercase(Locale.US) }
                ChartViewSortOption.CHANGE_DESC -> filtered.sortedByDescending { item ->
                    QuoteHub.resolveLiveSnapshot(liveQuotes, item.symbol)?.changePct ?: item.changePct
                }
                ChartViewSortOption.CHANGE_ASC -> filtered.sortedBy { item ->
                    QuoteHub.resolveLiveSnapshot(liveQuotes, item.symbol)?.changePct ?: item.changePct
                }
                ChartViewSortOption.TS_DESC -> filtered.sortedByDescending { item ->
                    val liveTs = TechnicalScoreHub.resolve(hubScores, item.symbol, selectedTf.label)?.score
                    liveTs ?: UnifiedScoreEngine.resolve(unifiedScores, item.symbol)?.tsScore ?: item.ts
                }
                ChartViewSortOption.MVG_DESC -> filtered.sortedByDescending { item ->
                    val res = MasterVolumeGainerHub.resolve(mvgSnapshots, item.symbol, activeMvgTf)
                    res?.score ?: -1
                }
                ChartViewSortOption.OSS_DESC -> filtered.sortedByDescending { item ->
                    UnifiedScoreEngine.resolve(unifiedScores, item.symbol)?.ossScore ?: -1
                }
                ChartViewSortOption.FS_DESC -> filtered.sortedByDescending { item ->
                    UnifiedScoreEngine.resolve(unifiedScores, item.symbol)?.fsScore ?: item.fs
                }
                ChartViewSortOption.RS_DESC -> filtered.sortedByDescending { item ->
                    UnifiedScoreEngine.resolve(unifiedScores, item.symbol)?.rsScore ?: item.rs ?: -1
                }
                ChartViewSortOption.SS_DESC -> filtered.sortedByDescending { item ->
                    UnifiedScoreEngine.resolve(unifiedScores, item.symbol)?.ssScore ?: -1
                }
                ChartViewSortOption.MS_DESC -> filtered.sortedByDescending { item ->
                    UnifiedScoreEngine.resolve(unifiedScores, item.symbol)?.msScore ?: -1
                }
            }
        }
    }

    // Base single-fetch 5m (range=5d) cache per symbol + zero-network cached 1D candles for S/R
    val base5mCache = remember { mutableStateMapOf<String, List<OhlcCandle>>() }
    val dailySrCache = remember { mutableStateMapOf<String, List<OhlcCandle>>() }
    // Derived resampled candles + aligned EMA 20/50/200 + S/R series keyed by "SYMBOL|TF|EMA"
    val candlesCache = remember { mutableStateMapOf<String, CachedChartSeries>() }
    val initialSeriesCache = remember { mutableStateMapOf<String, CachedChartSeries>() }
    val fetchSemaphore = remember { Semaphore(6) }

    val visibleBarCount = if (selectedTf == MultiChartTimeframeOption.M5) 75 else 70

    // Pre-compute initial seed candles (if already available in memory) strictly on Dispatchers.Default
    LaunchedEffect(uniqueItems, showEma50And200) {
        val pendingSeeds = uniqueItems.filter {
            it.initialCandles.size >= 2 && !initialSeriesCache.containsKey("${it.symbol}|$showEma50And200")
        }
        if (pendingSeeds.isEmpty()) return@LaunchedEffect
        val computedMap = withContext(Dispatchers.Default) {
            pendingSeeds.associate { item ->
                "${item.symbol}|$showEma50And200" to buildCachedChartSeries(
                    rawCandles = item.initialCandles,
                    includeEmaOverlays = showEma50And200,
                    visibleCount = 75,
                    symbol = item.symbol,
                    timeframeLabel = "SEED",
                    referencePrice = item.ltp.takeIf { it > 0.0 },
                    dailyCandlesForSr = dailySrCache[item.symbol].orEmpty()
                )
            }
        }
        initialSeriesCache.putAll(computedMap)
    }

    // Re-derive selected 5m / 10m / 15m / 30m series purely locally from base5mCache (ZERO extra network calls!)
    LaunchedEffect(uniqueItems, selectedTf, showEma50And200, base5mCache.size, dailySrCache.size) {
        if (base5mCache.isEmpty()) return@LaunchedEffect
        val pendingDerive = uniqueItems.filter { item ->
            val cacheKey = "${item.symbol}|${selectedTf.label}|$showEma50And200"
            base5mCache.containsKey(item.symbol) && !candlesCache.containsKey(cacheKey)
        }
        if (pendingDerive.isEmpty()) return@LaunchedEffect
        val derivedMap = withContext(Dispatchers.Default) {
            pendingDerive.mapNotNull { item ->
                val raw5m = base5mCache[item.symbol] ?: return@mapNotNull null
                val resampled = if (selectedTf == MultiChartTimeframeOption.M5) {
                    raw5m
                } else {
                    TechnicalIndicators.resampleIntradayCandles(raw5m, selectedTf.bucketSeconds)
                }
                if (resampled.size < 2) return@mapNotNull null
                val cacheKey = "${item.symbol}|${selectedTf.label}|$showEma50And200"
                val computed = buildCachedChartSeries(
                    rawCandles = resampled,
                    includeEmaOverlays = showEma50And200,
                    visibleCount = visibleBarCount,
                    symbol = item.symbol,
                    timeframeLabel = selectedTf.label,
                    referencePrice = item.ltp.takeIf { it > 0.0 },
                    dailyCandlesForSr = dailySrCache[item.symbol].orEmpty()
                )
                TechnicalScoreHub.updateForCandles(
                    symbol = item.symbol,
                    timeframeLabel = selectedTf.label,
                    candles = resampled,
                    livePrice = item.ltp.takeIf { it > 0.0 },
                    includeVwap = true
                )
                MasterVolumeGainerHub.updateFromCandles(
                    symbol = item.symbol,
                    timeframe = MvgTimeframe.fromLabel(selectedTf.label) ?: MvgTimeframe.M5,
                    candles = resampled,
                    cascadeDerived = (selectedTf == MultiChartTimeframeOption.M5)
                )
                cacheKey to computed
            }.toMap()
        }
        if (derivedMap.isNotEmpty()) {
            candlesCache.putAll(derivedMap)
        }
    }

    // Fetch real live 5m (range=5d) OHLCV candles AT MOST ONCE per symbol per IST session
    // strictly for visible viewport items (+ 2 prefetch buffer). Pause when app is backgrounded/screen off.
    LaunchedEffect(displayedItems, selectedTf, marketRepository, showEma50And200, cacheOnly) {
        if (marketRepository == null || displayedItems.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val first = (info.visibleItemsInfo.firstOrNull()?.index ?: 0).coerceAtLeast(0)
            val last = (info.visibleItemsInfo.lastOrNull()?.index ?: minOf(5, displayedItems.lastIndex))
                .plus(2)
                .coerceAtMost(displayedItems.lastIndex)
            first..last
        }
            .distinctUntilChanged()
            .collect { range ->
                if (!cacheOnly && !GrowApplication.isActivePollingAllowed()) {
                    GrowApplication.isActivePollingAllowedFlow.first { it }
                }
                val toFetch = ArrayList<MultiModeStockItem>()
                for (idx in range) {
                    val item = displayedItems.getOrNull(idx) ?: continue
                    val cacheKey = "${item.symbol}|${selectedTf.label}|$showEma50And200"
                    if (!base5mCache.containsKey(item.symbol) || !candlesCache.containsKey(cacheKey)) {
                        toFetch.add(item)
                    }
                }
                if (toFetch.isEmpty()) return@collect

                withContext(Dispatchers.IO) {
                    coroutineScope {
                        toFetch.map { item ->
                            async {
                                fetchSemaphore.withPermit {
                                    val cacheKey = "${item.symbol}|${selectedTf.label}|$showEma50And200"
                                    val querySymbol = when {
                                        item.symbol.contains('.') -> item.symbol
                                        item.exchange.equals("BSE", ignoreCase = true) -> "${item.symbol}.BO"
                                        else -> "${item.symbol}.NS"
                                    }
                                    val altSymbol = when {
                                        querySymbol.endsWith(".NS", ignoreCase = true) ->
                                            "${querySymbol.substringBeforeLast('.')}.BO"
                                        querySymbol.endsWith(".BO", ignoreCase = true) ->
                                            "${querySymbol.substringBeforeLast('.')}.NS"
                                        else -> null
                                    }

                                    // 1. Zero-network hydration of cached 1D candles for Daily/Weekly S/R
                                    val cachedDaily = dailySrCache[item.symbol] ?: run {
                                        val fromQuery = runCatching {
                                            marketRepository.getCachedDailyCandlesForSr(querySymbol)
                                        }.getOrDefault(emptyList())
                                        val fromPlain = if (fromQuery.size < 3 && querySymbol != item.symbol) {
                                            runCatching {
                                                marketRepository.getCachedDailyCandlesForSr(item.symbol)
                                            }.getOrDefault(emptyList())
                                        } else {
                                            emptyList()
                                        }
                                        val fromAlt = if (fromQuery.size < 3 && fromPlain.size < 3 && altSymbol != null) {
                                            runCatching {
                                                marketRepository.getCachedDailyCandlesForSr(altSymbol)
                                            }.getOrDefault(emptyList())
                                        } else {
                                            emptyList()
                                        }
                                        (fromQuery.takeIf { it.size >= 3 }
                                            ?: fromPlain.takeIf { it.size >= 3 }
                                            ?: fromAlt).orEmpty()
                                    }
                                    if (cachedDaily.size >= 3 && !dailySrCache.containsKey(item.symbol)) {
                                        withContext(Dispatchers.Main) {
                                            dailySrCache[item.symbol] = cachedDaily
                                        }
                                    }

                                    // 2. Cache-first 5m (range=5d) lookup (zero network calls when cached or cacheOnly=true)
                                    val existing5m = base5mCache[item.symbol]
                                    val raw5mCandles = if (!existing5m.isNullOrEmpty()) {
                                        existing5m
                                    } else {
                                        val cachedPeriod = runCatching {
                                            marketRepository.getCachedChartImmediately(querySymbol, ChartPeriodTimeframe.D1)
                                                ?.takeIf { it.candles.size >= 2 }
                                                ?: (if (querySymbol != item.symbol) {
                                                    marketRepository.getCachedChartImmediately(item.symbol, ChartPeriodTimeframe.D1)
                                                        ?.takeIf { it.candles.size >= 2 }
                                                } else null)
                                                ?: (if (altSymbol != null) {
                                                    marketRepository.getCachedChartImmediately(altSymbol, ChartPeriodTimeframe.D1)
                                                        ?.takeIf { it.candles.size >= 2 }
                                                } else null)
                                        }.getOrNull()

                                        val fetched = if (cachedPeriod != null) {
                                            cachedPeriod.candles
                                        } else if (cacheOnly) {
                                            item.initialCandles
                                        } else {
                                            var result = runCatching {
                                                marketRepository.fetchChartForPeriod(
                                                    symbol = querySymbol,
                                                    period = ChartPeriodTimeframe.D1,
                                                    forceRefresh = false
                                                )
                                            }.getOrElse { e ->
                                                if (e is CancellationException) throw e
                                                Result.failure(e)
                                            }
                                            if ((result.isFailure || result.getOrNull()?.candles.isNullOrEmpty()) && altSymbol != null) {
                                                val fallback = runCatching {
                                                    marketRepository.fetchChartForPeriod(
                                                        symbol = altSymbol,
                                                        period = ChartPeriodTimeframe.D1,
                                                        forceRefresh = false
                                                    )
                                                }.getOrElse { e ->
                                                    if (e is CancellationException) throw e
                                                    Result.failure(e)
                                                }
                                                if (fallback.isSuccess && !fallback.getOrNull()?.candles.isNullOrEmpty()) {
                                                    result = fallback
                                                }
                                            }
                                            result.getOrNull()?.candles.orEmpty()
                                        }
                                        if (fetched.isNotEmpty()) {
                                            withContext(Dispatchers.Main) {
                                                base5mCache[item.symbol] = fetched
                                            }
                                        }
                                        fetched
                                    }

                                    if (raw5mCandles.size >= 2) {
                                        val computedBundle = withContext(Dispatchers.Default) {
                                            val resampled = if (selectedTf == MultiChartTimeframeOption.M5) {
                                                raw5mCandles
                                            } else {
                                                TechnicalIndicators.resampleIntradayCandles(raw5mCandles, selectedTf.bucketSeconds)
                                            }
                                            if (resampled.size < 2) return@withContext null
                                            val computed = buildCachedChartSeries(
                                                rawCandles = resampled,
                                                includeEmaOverlays = showEma50And200,
                                                visibleCount = visibleBarCount,
                                                symbol = item.symbol,
                                                timeframeLabel = selectedTf.label,
                                                referencePrice = item.ltp.takeIf { it > 0.0 },
                                                dailyCandlesForSr = cachedDaily
                                            )
                                            TechnicalScoreHub.updateForCandles(
                                                symbol = item.symbol,
                                                timeframeLabel = selectedTf.label,
                                                candles = resampled,
                                                livePrice = item.ltp.takeIf { it > 0.0 },
                                                includeVwap = true
                                            )
                                            MasterVolumeGainerHub.updateFromCandles(
                                                symbol = item.symbol,
                                                timeframe = MvgTimeframe.fromLabel(selectedTf.label) ?: MvgTimeframe.M5,
                                                candles = resampled,
                                                cascadeDerived = (selectedTf == MultiChartTimeframeOption.M5)
                                            )
                                            computed
                                        }
                                        if (computedBundle != null) {
                                            withContext(Dispatchers.Main) {
                                                candlesCache[cacheKey] = computedBundle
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

    // Lifecycle-aware live candle refresh during NSE/BSE market hours:
    // Portfolio & Watchlist (isPriorityLive = true) bypass cacheOnly/Saver throttling (12s interval);
    // other visible tabs refresh every 25s when live. Stops cleanly when leaving screen or backgrounding.
    val chartsLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(chartsLifecycleOwner, displayedItems, selectedTf, marketRepository, showEma50And200, isPriorityLive, cacheOnly) {
        if (marketRepository == null || displayedItems.isEmpty()) return@LaunchedEffect
        if (cacheOnly && !isPriorityLive) return@LaunchedEffect
        chartsLifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            val pollIntervalMs = if (isPriorityLive) 12_000L else 25_000L
            while (true) {
                kotlinx.coroutines.delay(pollIntervalMs)
                if (!com.example.util.MarketHoursUtil.isIndianMarketOpen()) continue
                if (!isPriorityLive && !GrowApplication.isActivePollingAllowed()) continue
                val info = listState.layoutInfo
                val first = (info.visibleItemsInfo.firstOrNull()?.index ?: 0).coerceAtLeast(0)
                val last = (info.visibleItemsInfo.lastOrNull()?.index ?: minOf(4, displayedItems.lastIndex))
                    .coerceAtMost(displayedItems.lastIndex)
                if (first > last) continue
                val visibleTargets = (first..last).mapNotNull { displayedItems.getOrNull(it) }.take(6)
                withContext(Dispatchers.IO) {
                    coroutineScope {
                        visibleTargets.map { item ->
                            async {
                                fetchSemaphore.withPermit {
                                    val querySymbol = when {
                                        item.symbol.contains('.') -> item.symbol
                                        item.exchange.equals("BSE", ignoreCase = true) -> "${item.symbol}.BO"
                                        else -> "${item.symbol}.NS"
                                    }
                                    val fresh = runCatching {
                                        marketRepository.fetchChartForPeriod(
                                            symbol = querySymbol,
                                            period = ChartPeriodTimeframe.D1,
                                            forceRefresh = true
                                        )
                                    }.onFailure { err ->
                                        if (err is kotlinx.coroutines.CancellationException) throw err
                                    }.getOrNull()?.getOrNull()?.candles.orEmpty()
                                    if (fresh.size < 2) return@withPermit
                                    val resampled = if (selectedTf == MultiChartTimeframeOption.M5) {
                                        fresh
                                    } else {
                                        TechnicalIndicators.resampleIntradayCandles(fresh, selectedTf.bucketSeconds)
                                    }
                                    if (resampled.size < 2) return@withPermit
                                    val cacheKey = "${item.symbol}|${selectedTf.label}|$showEma50And200"
                                    val computed = withContext(Dispatchers.Default) {
                                        val c = buildCachedChartSeries(
                                            rawCandles = resampled,
                                            includeEmaOverlays = showEma50And200,
                                            visibleCount = visibleBarCount,
                                            symbol = item.symbol,
                                            timeframeLabel = selectedTf.label,
                                            referencePrice = item.ltp.takeIf { it > 0.0 },
                                            dailyCandlesForSr = dailySrCache[item.symbol].orEmpty()
                                        )
                                        TechnicalScoreHub.updateForCandles(
                                            symbol = item.symbol,
                                            timeframeLabel = selectedTf.label,
                                            candles = resampled,
                                            livePrice = item.ltp.takeIf { it > 0.0 },
                                            includeVwap = true
                                        )
                                        MasterVolumeGainerHub.updateFromCandles(
                                            symbol = item.symbol,
                                            timeframe = MvgTimeframe.fromLabel(selectedTf.label) ?: MvgTimeframe.M5,
                                            candles = resampled,
                                            cascadeDerived = (selectedTf == MultiChartTimeframeOption.M5)
                                        )
                                        c
                                    }
                                    withContext(Dispatchers.Main) {
                                        base5mCache[item.symbol] = fresh
                                        candlesCache[cacheKey] = computed
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }
            }
        }
    }

    val showEma20 = showEma50And200 && (emaMode == MultiChartEmaOverlayMode.EMA_20_50 || emaMode == MultiChartEmaOverlayMode.BOTH)
    val showEma50 = showEma50And200
    val showEma200 = showEma50And200 && (emaMode == MultiChartEmaOverlayMode.EMA_50_200 || emaMode == MultiChartEmaOverlayMode.BOTH)

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_wide_charts_container")
    ) {
        // Toolbar row 1: Candle / Line / Area toggle + 5m / 15m / 30m / 1h / 1D timeframe selector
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

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                allowedIntradayTfs.forEach { tf ->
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
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (active) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        // Toolbar row 2: Compact EMA overlay selector (EMA 20/50 | EMA 50/200 | Both) + color legend
        if (showEma50And200) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("tv_chart_ema_toolbar"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MultiChartEmaOverlayMode.entries.forEach { mode ->
                        val active = emaMode == mode
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(
                                0.75.dp,
                                if (active) marketColors.vwapCyan else marketColors.cardBorder
                            ),
                            modifier = Modifier
                                .clickable { emaMode = mode }
                                .testTag("tv_chart_ema_mode_${mode.name.lowercase(Locale.US)}")
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                            )
                        }
                    }

                    if (showSupportResistanceToggle) {
                        val srActive = showSupportResistance
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (srActive) marketColors.gainContainer.copy(alpha = 0.75f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(
                                0.75.dp,
                                if (srActive) marketColors.gain else marketColors.cardBorder
                            ),
                            modifier = Modifier
                                .clickable { showSupportResistance = !showSupportResistance }
                                .testTag("tv_chart_sr_toggle")
                        ) {
                            Text(
                                text = "S/R",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = if (srActive) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (srActive) marketColors.gain else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .horizontalScroll(rememberScrollState())
                        .testTag("tv_chart_ema_legend"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showEma20) {
                        EmaLegendItem("20", marketColors.vwapCyan)
                    }
                    if (showEma50) {
                        EmaLegendItem("50", marketColors.signalAmber)
                    }
                    if (showEma200) {
                        EmaLegendItem("200", marketColors.emaPurple)
                    }
                }
            }
        }

        // Toolbar row 3: Compact Symbol Search/Filter & Sort controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .testTag("tv_chart_filter_sort_toolbar"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSearchExpanded || chartSearchQuery.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 32.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Filter chart symbols",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (chartSearchQuery.isEmpty()) {
                                Text(
                                    text = "Filter symbol or name...",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = marketColors.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = chartSearchQuery,
                                onValueChange = { chartSearchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("tv_chart_search_input")
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(22.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .clickable {
                                    chartSearchQuery = ""
                                    isSearchExpanded = false
                                }
                                .testTag("tv_chart_search_clear")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = marketColors.subtleText,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(0.75.dp, marketColors.cardBorder),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { isSearchExpanded = true }
                        .testTag("tv_chart_search_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search symbols in Charts View",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Symbol (${displayedItems.size})",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
            }

            Box {
                val sortActive = selectedSort != ChartViewSortOption.DEFAULT
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (sortActive) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    },
                    border = BorderStroke(
                        0.75.dp,
                        if (sortActive) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { showSortMenu = true }
                        .testTag("tv_chart_sort_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapVert,
                            contentDescription = "Sort charts",
                            tint = if (sortActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (sortActive) selectedSort.shortLabel else "Sort",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (sortActive) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (sortActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            tint = if (sortActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                    modifier = Modifier.testTag("tv_chart_sort_menu")
                ) {
                    ChartViewSortOption.entries.forEach { option ->
                        val isSelected = selectedSort == option
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = option.menuLabel,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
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
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                selectedSort = option
                                showSortMenu = false
                            },
                            modifier = Modifier.testTag("tv_chart_sort_opt_${option.name.lowercase(Locale.US)}")
                        )
                    }
                }
            }
        }

        if (displayedItems.isEmpty() && chartSearchQuery.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No charts match \"$chartSearchQuery\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = marketColors.subtleText
                )
            }
        } else {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("tv_wide_charts_list"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(top = 2.dp, bottom = 14.dp)
        ) {
            items(
                items = displayedItems,
                key = { it.symbol },
                contentType = { "tv_wide_chart_card" }
            ) { baseItem ->
                val liveSnap = QuoteHub.resolveLiveSnapshot(liveQuotes, baseItem.symbol)
                val item = remember(baseItem, liveSnap) {
                    baseItem.applyLiveQuoteSnapshot(liveSnap)
                }
                val cacheKey = "${item.symbol}|${selectedTf.label}|$showEma50And200"
                val chartSeries = candlesCache[cacheKey]
                    ?: initialSeriesCache["${item.symbol}|$showEma50And200"]
                    ?: CachedChartSeries(candles = item.initialCandles.takeLast(70))
                val liveCandles = remember(
                    chartSeries.candles,
                    item.ltp,
                    item.currentVolume,
                    liveSnap?.exchangeTimestampMillis,
                    liveSnap?.fetchedAtMillis,
                    selectedTf.bucketSeconds
                ) {
                    if (chartSeries.candles.isNotEmpty() && item.ltp.isFinite() && item.ltp > 0.0) {
                        MarketRepository.patchCandlesWithLiveQuote(
                            candles = chartSeries.candles,
                            livePrice = item.ltp,
                            liveVolume = item.currentVolume,
                            intervalSeconds = selectedTf.bucketSeconds,
                            nowMillis = liveSnap?.exchangeTimestampMillis?.takeIf { it > 0L }
                                ?: liveSnap?.fetchedAtMillis?.takeIf { it > 0L }
                                ?: System.currentTimeMillis()
                        )
                    } else {
                        chartSeries.candles
                    }
                }
                val isMarketOpenNow = com.example.util.MarketHoursUtil.isIndianMarketOpen()
                val exTs = liveSnap?.exchangeTimestampMillis?.takeIf { it > 0L } ?: 0L
                val fetchTs = liveSnap?.fetchedAtMillis?.takeIf { it > 0L } ?: 0L
                val lastCandleTs = liveCandles.lastOrNull()?.timestampSec?.takeIf { it > 0L }?.times(1000L) ?: 0L
                val badgeTs = when {
                    exTs > 0L -> exTs
                    lastCandleTs > 0L -> lastCandleTs
                    fetchTs > 0L -> fetchTs
                    else -> 0L
                }
                val nowMs = System.currentTimeMillis()
                val isFreshLive = !cacheOnly && isMarketOpenNow && exTs > 0L && (nowMs - exTs) <= 120_000L
                val isDelayed = !cacheOnly && isMarketOpenNow && exTs > 0L && (nowMs - exTs) in 120_001L..900_000L
                val istSecClock = if (badgeTs > 0L) {
                    runCatching {
                        java.text.SimpleDateFormat("HH:mm:ss", Locale.US).apply {
                            timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
                        }.format(java.util.Date(badgeTs))
                    }.getOrDefault(Formatters.formatUpdatedTime(badgeTs))
                } else ""
                val badgeLabel = when {
                    !isMarketOpenNow -> if (badgeTs > 0L) "CLOSED • ${Formatters.formatUpdatedTime(badgeTs)}" else "CLOSED"
                    isFreshLive -> "LIVE • $istSecClock IST"
                    isDelayed -> "DELAYED • ${Formatters.formatUpdatedTime(badgeTs)}"
                    badgeTs > 0L -> "CACHED • ${Formatters.formatUpdatedTime(badgeTs)}"
                    else -> "CACHED"
                }
                val badgeFg = when {
                    isFreshLive -> marketColors.gain
                    isDelayed -> marketColors.signalAmber
                    else -> marketColors.subtleText
                }
                val badgeBg = when {
                    isFreshLive -> marketColors.gain.copy(alpha = 0.14f)
                    isDelayed -> marketColors.signalAmber.copy(alpha = 0.14f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                }
                val isPositive = item.changePct >= 0.0
                val trendColor = if (isPositive) marketColors.gain else marketColors.loss
                val activeCross = if (!showEma50And200) {
                    EmaCrossDetection(null, null)
                } else {
                    when (emaMode) {
                        MultiChartEmaOverlayMode.EMA_20_50 -> chartSeries.cross20_50
                        MultiChartEmaOverlayMode.EMA_50_200 -> chartSeries.cross50_200
                        MultiChartEmaOverlayMode.BOTH -> chartSeries.cross20_50.takeIf { it.signal != null } ?: chartSeries.cross50_200
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.75.dp, marketColors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onStockClick(item.symbol) }
                        .testTag("tv_wide_chart_card_${item.ticker}")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Compact stock header with Symbol, TS / FS / RS pills, Golden/Death Cross badge, LTP, %Chg
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 6.dp)
                            ) {
                                Text(
                                    text = item.ticker,
                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                activeCross.signal?.let { cross ->
                                    val badgeColor = if (cross.isBullish) marketColors.gain else marketColors.loss
                                    val badgeBg = if (cross.isBullish) marketColors.gainContainer else marketColors.lossContainer
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = badgeBg,
                                        modifier = Modifier.testTag("tv_chart_cross_badge_${item.ticker}")
                                    ) {
                                        Text(
                                            text = cross.label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = badgeColor,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                val hubChartTs = TechnicalScoreHub.resolve(hubScores, item.symbol, selectedTf.label)
                                val chartTsScore = liveSnap?.tsScore ?: hubChartTs?.score ?: item.ts
                                val chartTsRating = liveSnap?.tsRating ?: hubChartTs?.scoreRating ?: TechnicalIndicators.ratingForScore(chartTsScore)
                                val (tsFg, tsBg) = scoreColors(chartTsRating, marketColors)
                                MiniScoreChip("TS $chartTsScore · ${chartTsRating.label}", tsFg, tsBg)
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp)
                                .padding(bottom = 3.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = badgeBg,
                                border = BorderStroke(0.5.dp, badgeFg.copy(alpha = 0.35f)),
                                modifier = Modifier.testTag("tv_chart_timestamp_badge_${item.ticker}")
                            ) {
                                Text(
                                    text = badgeLabel,
                                    style = TabularPriceStyle.copy(
                                        fontSize = 8.5.sp,
                                        fontWeight = if (isFreshLive) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = badgeFg,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                )
                            }
                        }

                        if (liveCandles.size >= 2) {
                            val activeSr = if (showSupportResistanceToggle && showSupportResistance) {
                                chartSeries.supportResistance
                            } else {
                                null
                            }
                            WideLiveMiniChartCanvas(
                                candles = liveCandles,
                                ema20 = if (showEma20) chartSeries.ema20 else emptyList(),
                                ema50 = if (showEma50) chartSeries.ema50 else emptyList(),
                                ema200 = if (showEma200) chartSeries.ema200 else emptyList(),
                                supportResistance = activeSr,
                                crossoverIndex = activeCross.visibleCrossIndex,
                                crossoverIsBullish = activeCross.signal?.isBullish,
                                ema20_50CrossMarkers = if (showEma20 && showEma50) chartSeries.visibleCross20_50List else emptyList(),
                                chartType = chartType,
                                gainColor = marketColors.gain,
                                lossColor = marketColors.loss,
                                gridColor = marketColors.cardBorder.copy(alpha = 0.35f),
                                trendColor = trendColor,
                                ema20Color = marketColors.vwapCyan,
                                ema50Color = marketColors.signalAmber,
                                ema200Color = marketColors.emaPurple,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(StockChartCardHeight)
                            )
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(240.dp)
                            ) {
                                Text(
                                    text = if (cacheOnly) {
                                        "No cached ${selectedTf.label} candles yet"
                                    } else {
                                        "Loading live ${selectedTf.label} candles…"
                                    },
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
}

@Composable
private fun EmaLegendItem(periodLabel: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 10.dp, height = 2.dp)
                .background(color, RoundedCornerShape(1.dp))
        )
        Text(
            text = periodLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
            color = color,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun MiniScoreChip(
    text: String,
    accent: Color,
    bgColor: Color = accent.copy(alpha = 0.14f)
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = bgColor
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
    ema20: List<Double?> = emptyList(),
    ema50: List<Double?> = emptyList(),
    ema200: List<Double?> = emptyList(),
    supportResistance: SupportResistanceOverlay? = null,
    crossoverIndex: Int? = null,
    crossoverIsBullish: Boolean? = null,
    ema20_50CrossMarkers: List<Pair<Int, Boolean>> = emptyList(),
    chartType: MultiChartDrawType,
    gainColor: Color,
    lossColor: Color,
    gridColor: Color,
    trendColor: Color,
    ema20Color: Color = Color.Unspecified,
    ema50Color: Color = Color.Unspecified,
    ema200Color: Color = Color.Unspecified,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val dashedEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f) }
    val weeklyDashedEffect = remember { PathEffect.dashPathEffect(floatArrayOf(16f, 6f), 0f) }
    val labelTextPaint = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(density) { 8.5.sp.toPx() }
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            textAlign = android.graphics.Paint.Align.RIGHT
        }
    }
    val crossTagPaint = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(density) { 7.5.sp.toPx() }
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    val labelBgPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val labelBorderPaint = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = with(density) { 0.75.dp.toPx() }
        }
    }
    val gainArgb = remember(gainColor) { gainColor.toArgb() }
    val lossArgb = remember(lossColor) { lossColor.toArgb() }
    val gainBorderArgb = remember(gainColor) { gainColor.copy(alpha = 0.55f).toArgb() }
    val lossBorderArgb = remember(lossColor) { lossColor.copy(alpha = 0.55f).toArgb() }
    val pillDarkBgArgb = remember { Color(0xD40A0D12).toArgb() }
    val minLabelGapPx = remember(density) { with(density) { 14.dp.toPx() } }
    val labelPadHPx = remember(density) { with(density) { 4.dp.toPx() } }
    val labelPadVPx = remember(density) { with(density) { 1.5.dp.toPx() } }
    val labelCornerPx = remember(density) { with(density) { 3.dp.toPx() } }
    val labelOffsetYPx = remember(density) { with(density) { 2.dp.toPx() } }
    val leftEdgePadPx = remember(density) { with(density) { 4.dp.toPx() } }
    val crossTriRadiusPx = remember(density) { with(density) { 4.dp.toPx() } }
    val rightInsetPx = remember(density) { with(density) { 8.dp.toPx() } }

    Canvas(modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
        if (candles.size < 2 || size.width <= 0f || size.height <= 0f) return@Canvas

        var minPrice = Double.POSITIVE_INFINITY
        var maxPrice = Double.NEGATIVE_INFINITY
        var maxVolume = 0L
        for (c in candles) {
            if (!c.low.isFinite() || !c.high.isFinite()) continue
            if (c.low < minPrice) minPrice = c.low
            if (c.high > maxPrice) maxPrice = c.high
            if (c.volume > maxVolume) maxVolume = c.volume
        }
        if (!minPrice.isFinite() || !maxPrice.isFinite()) return@Canvas

        fun includeSeriesBounds(series: List<Double?>) {
            for (v in series) {
                if (v != null && v.isFinite()) {
                    if (v < minPrice) minPrice = v
                    if (v > maxPrice) maxPrice = v
                }
            }
        }
        includeSeriesBounds(ema20)
        includeSeriesBounds(ema50)
        includeSeriesBounds(ema200)

        val baseSpan = (maxPrice - minPrice).takeIf { it.isFinite() && it > 1e-6 } ?: 1.0
        val srLevels = if (supportResistance != null) {
            (supportResistance.resistances + supportResistance.supports).filter { lv ->
                lv.price.isFinite() &&
                    lv.price >= minPrice - baseSpan * 0.45 &&
                    lv.price <= maxPrice + baseSpan * 0.45
            }
        } else {
            emptyList()
        }
        for (lv in srLevels) {
            if (lv.price < minPrice) minPrice = lv.price
            if (lv.price > maxPrice) maxPrice = lv.price
        }

        val span = (maxPrice - minPrice).takeIf { it.isFinite() && it > 1e-6 } ?: 1.0
        val pad = span * 0.08
        val lowBound = minPrice - pad
        val range = (maxPrice + pad) - lowBound

        val w = size.width
        val plotW = (w - rightInsetPx).coerceAtLeast(w * 0.6f)
        val h = size.height
        val stepX = plotW / candles.size.toFloat()

        // Subtle horizontal reference grid lines
        for (i in 1..3) {
            val gy = h * (i / 4f)
            drawLine(color = gridColor, start = Offset(0f, gy), end = Offset(w, gy), strokeWidth = 1f)
        }

        fun priceToY(p: Double): Float = (h - (((p - lowBound) / range) * h).toFloat()).coerceIn(2f, h - 2f)

        // Subtle volume histogram along bottom 18% of chart
        if (maxVolume > 0L) {
            val volMaxH = h * 0.18f
            val volBarW = (stepX * 0.6f).coerceIn(1.2f, 12f)
            for (idx in candles.indices) {
                val c = candles[idx]
                if (c.volume <= 0L) continue
                val vh = ((c.volume.toFloat() / maxVolume.toFloat()) * volMaxH).coerceAtLeast(1f)
                val vx = idx * stepX + (stepX - volBarW) / 2f
                val vColor = if (c.close >= c.open) gainColor.copy(alpha = 0.22f) else lossColor.copy(alpha = 0.22f)
                drawRect(
                    color = vColor,
                    topLeft = Offset(vx, h - vh),
                    size = Size(volBarW, vh)
                )
            }
        }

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

        // Full-width Support & Resistance dashed lines drawn across the entire canvas
        val orderedSrLevels = if (srLevels.isNotEmpty()) {
            srLevels.sortedBy { priceToY(it.price) }
        } else {
            emptyList()
        }
        if (orderedSrLevels.isNotEmpty()) {
            for (lv in orderedSrLevels) {
                val lineY = priceToY(lv.price)
                val isWeeklyLevel = lv.label.startsWith("W-")
                val lineColor = if (lv.isResistance) {
                    lossColor.copy(alpha = if (isWeeklyLevel) 0.88f else 0.72f)
                } else {
                    gainColor.copy(alpha = if (isWeeklyLevel) 0.88f else 0.72f)
                }
                drawLine(
                    color = lineColor,
                    start = Offset(0f, lineY),
                    end = Offset(w, lineY),
                    strokeWidth = if (isWeeklyLevel) 1.9f else 1.25f,
                    pathEffect = if (isWeeklyLevel) weeklyDashedEffect else dashedEffect
                )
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

        // Overlay slow-to-fast EMAs for crisp Golden/Death Cross visibility
        drawEmaOverlay(ema200, ema200Color)
        drawEmaOverlay(ema50, ema50Color)
        drawEmaOverlay(ema20, ema20Color)

        // Crisp EMA 20 / EMA 50 Golden Cross (GC) / Death Cross (DC) triangle markers
        if (ema20_50CrossMarkers.isNotEmpty()) {
            ema20_50CrossMarkers.forEach { (idx, isGolden) ->
                if (idx !in candles.indices) return@forEach
                val crossPrice = ema20.getOrNull(idx)
                    ?: ema50.getOrNull(idx)
                    ?: candles[idx].close
                if (!crossPrice.isFinite()) return@forEach
                val cx = idx * stepX + stepX / 2f
                val cy = priceToY(crossPrice).coerceIn(crossTriRadiusPx * 2.5f, (h - crossTriRadiusPx * 2.5f).coerceAtLeast(crossTriRadiusPx * 2.5f))
                val markerColor = if (isGolden) gainColor else lossColor
                val r = crossTriRadiusPx
                val tri = Path().apply {
                    if (isGolden) {
                        moveTo(cx, cy - r * 1.25f)
                        lineTo(cx - r * 0.95f, cy + r * 0.65f)
                        lineTo(cx + r * 0.95f, cy + r * 0.65f)
                    } else {
                        moveTo(cx, cy + r * 1.25f)
                        lineTo(cx - r * 0.95f, cy - r * 0.65f)
                        lineTo(cx + r * 0.95f, cy - r * 0.65f)
                    }
                    close()
                }
                drawPath(path = tri, color = markerColor)
                val tag = if (isGolden) "GC" else "DC"
                drawIntoCanvas { canvas ->
                    crossTagPaint.color = if (isGolden) gainArgb else lossArgb
                    val fm = crossTagPaint.fontMetrics
                    val clampedX = cx.coerceIn(14f, (plotW - 14f).coerceAtLeast(14f))
                    val baseline = if (isGolden) {
                        (cy - r * 1.45f - fm.descent).coerceAtLeast(-fm.ascent + 1f)
                    } else {
                        (cy + r * 1.45f - fm.ascent).coerceAtMost(h - fm.descent - 1f)
                    }
                    canvas.nativeCanvas.drawText(tag, clampedX, baseline, crossTagPaint)
                }
            }
        } else if (crossoverIndex != null && crossoverIsBullish != null && crossoverIndex in candles.indices) {
            // Fallback subtle crossover highlight dot for EMA 50/200 mode
            val crossPrice = ema50.getOrNull(crossoverIndex)
                ?: ema20.getOrNull(crossoverIndex)
                ?: candles[crossoverIndex].close
            if (crossPrice.isFinite()) {
                val cx = crossoverIndex * stepX + stepX / 2f
                val cy = priceToY(crossPrice)
                val dotColor = if (crossoverIsBullish) gainColor else lossColor
                drawCircle(color = dotColor.copy(alpha = 0.28f), radius = 8f, center = Offset(cx, cy))
                drawCircle(color = dotColor, radius = 3.8f, center = Offset(cx, cy))
            }
        }

        // Overlay compact semi-transparent AMOLED dark S/R pill labels directly above (R) / below (S)
        // their dashed lines along the left/inward edge so rightmost recent candles remain unobstructed.
        if (orderedSrLevels.isNotEmpty()) {
            val placedRects = ArrayList<Pair<Float, Float>>(orderedSrLevels.size) // (topY, bottomY)
            for (lv in orderedSrLevels) {
                val lineY = priceToY(lv.price)
                val priceText = if (lv.price >= 1000.0) {
                    "₹${lv.price.roundToLong()}"
                } else {
                    String.format(Locale.US, "₹%.1f", lv.price)
                }
                val text = "${lv.label} $priceText"
                val isDeeper = lv.label.contains("2") || lv.label.contains("3")
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val textW = labelTextPaint.measureText(text)
                    val fm = labelTextPaint.fontMetrics
                    val textH = fm.descent - fm.ascent
                    val pillH = textH + labelPadVPx * 2f
                    val pillW = textW + labelPadHPx * 2f
                    var pillTop = if (lv.isResistance) {
                        lineY - pillH - labelOffsetYPx
                    } else {
                        lineY + labelOffsetYPx
                    }
                    if (pillTop < 2f) pillTop = lineY + labelOffsetYPx
                    if (pillTop + pillH > h - 2f) pillTop = lineY - pillH - labelOffsetYPx
                    for ((prevTop, prevBot) in placedRects) {
                        if (pillTop < prevBot + 2f && pillTop + pillH > prevTop - 2f) {
                            pillTop = if (prevBot + 2f + pillH <= h - 2f) {
                                prevBot + 2f
                            } else {
                                (prevTop - pillH - 2f).coerceAtLeast(2f)
                            }
                        }
                    }
                    pillTop = pillTop.coerceIn(2f, (h - pillH - 2f).coerceAtLeast(2f))
                    val pillBottom = pillTop + pillH
                    placedRects.add(pillTop to pillBottom)

                    val bgLeft = if (isDeeper) {
                        (w * 0.34f - pillW / 2f).coerceIn(leftEdgePadPx, (w - pillW - rightInsetPx).coerceAtLeast(leftEdgePadPx))
                    } else {
                        leftEdgePadPx
                    }
                    val bgRight = bgLeft + pillW
                    labelBgPaint.color = pillDarkBgArgb
                    native.drawRoundRect(
                        bgLeft,
                        pillTop,
                        bgRight,
                        pillBottom,
                        labelCornerPx,
                        labelCornerPx,
                        labelBgPaint
                    )
                    labelBorderPaint.color = if (lv.isResistance) lossBorderArgb else gainBorderArgb
                    native.drawRoundRect(
                        bgLeft,
                        pillTop,
                        bgRight,
                        pillBottom,
                        labelCornerPx,
                        labelCornerPx,
                        labelBorderPaint
                    )
                    labelTextPaint.color = if (lv.isResistance) lossArgb else gainArgb
                    val baseline = pillTop + labelPadVPx - fm.ascent
                    native.drawText(text, bgRight - labelPadHPx, baseline, labelTextPaint)
                }
            }
        }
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
    preserveInputOrder: Boolean = false,
    showCachedStatsOnTiles: Boolean = false,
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
    val vgMap by VolumeGainerEngine.results.collectAsStateWithLifecycle()
    val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
    val liveQuotes by QuoteHub.sharedLiveQuotes.collectAsStateWithLifecycle()

    val sorted = remember(items, liveQuotes, metricToggle, isPortfolio, preserveInputOrder) {
        val unique = items.distinctBy { it.symbol }.map { item ->
            item.applyLiveQuoteSnapshot(QuoteHub.resolveLiveSnapshot(liveQuotes, item.symbol))
        }
        if (preserveInputOrder) {
            unique
        } else {
            unique.sortedByDescending { item ->
                if (isPortfolio && metricToggle == HeatmapMetricToggle.PNL) {
                    item.pnlPct ?: item.changePct
                } else {
                    item.changePct
                }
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
                        val tileHeight = when {
                            isPortfolio && sizingToggle == HeatmapSizingToggle.VALUE -> {
                                val ratio = (item.holdingValue / maxHoldingVal).coerceIn(0.0, 1.0)
                                (68 + (ratio * 34).toInt()).dp
                            }
                            showCachedStatsOnTiles -> 84.dp
                            else -> 74.dp
                        }
                        val cachedVgPct = if (showCachedStatsOnTiles) {
                            item.vgChangePctFor(VolumeGainerMetric.PREV, vgMap) ?: item.volumeChangePct
                        } else null
                        val cachedTs = if (showCachedStatsOnTiles) {
                            item.tsScoreFor(ChartTimeframe.M15, hubScores)
                        } else null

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
                                if (showCachedStatsOnTiles) {
                                    val vgText = cachedVgPct?.let {
                                        "VG ${VolumeGainerEngine.formatCompactPercent(it)}"
                                    } ?: "VG —"
                                    val tsText = "TS ${cachedTs ?: item.ts}"
                                    Text(
                                        text = "$vgText • $tsText",
                                        style = TabularPriceStyle.copy(
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = Color.White.copy(alpha = 0.92f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (item.matchedGroups.isNotEmpty()) {
                                    Text(
                                        text = item.matchedGroups.joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = Color.White.copy(alpha = 0.95f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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

private fun computeHeatmapTileBg(pct: Double, maxScale: Double, gain: Color, loss: Color): Color {
    val safePct = if (pct.isFinite()) pct else 0.0
    val intensity = (abs(safePct) / maxScale).coerceIn(0.22, 1.0).toFloat()
    val base = if (safePct >= 0.0) gain else loss
    return base.copy(alpha = 0.45f + 0.50f * intensity)
}
