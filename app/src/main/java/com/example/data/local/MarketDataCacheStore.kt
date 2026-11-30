package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketIndex
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

private val Context.marketCacheDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "market_cache_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

@Serializable
data class CachedMarketIndex(
    val symbol: String,
    val displayName: String,
    val price: Double,
    val previousClose: Double,
    val change: Double,
    val changePercent: Double,
    val lastUpdatedMillis: Long
)

@Serializable
data class CachedDashboardStock(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val sector: String,
    val exchange: String = "NSE",
    val marketCapCategoryName: String,
    val marketCapCr: Long,
    val isGrowwMostBought: Boolean = false,
    val mostBoughtRank: Int = Int.MAX_VALUE,
    val mtfLeverage: Int? = null,
    val lastPrice: Double,
    val previousClose: Double,
    val openPrice: Double,
    val dayHigh: Double,
    val dayLow: Double,
    val week52High: Double,
    val week52Low: Double,
    val volume: Long,
    val weekAvgVolume: Long,
    val volumeVsWeekAvgPercent: Double,
    val changePercent: Double,
    val rsi14: Double,
    val macdLine: Double,
    val macdSignal: Double,
    val macdHistogram: Double,
    val isMacdBullish: Boolean,
    val vwap: Double,
    val volumeRatio: Double,
    val primarySignalName: String,
    val technicalScore: Int,
    val technicalRatingName: String,
    val fundamentalScore: Int,
    val fundamentalRatingName: String,
    val qoqGrowthPct: Double,
    val qoqYoyGrowthPct: Double,
    val ttmGrowthPct: Double,
    val yoyGrowthPct: Double,
    val peRatio: Double,
    val roePct: Double,
    val salesQoqGrowthPct: Double? = null,
    val salesQoqYoyGrowthPct: Double? = null,
    val salesTtmGrowthPct: Double? = null,
    val salesYoyGrowthPct: Double? = null,
    val profitQoqGrowthPct: Double? = null,
    val profitQoqYoyGrowthPct: Double? = null,
    val profitTtmGrowthPct: Double? = null,
    val profitYoyGrowthPct: Double? = null,
    val epsQoqGrowthPct: Double? = null,
    val epsQoqYoyGrowthPct: Double? = null,
    val epsTtmGrowthPct: Double? = null,
    val epsYoyGrowthPct: Double? = null,
    val ebitdaQoqGrowthPct: Double? = null,
    val ebitdaQoqYoyGrowthPct: Double? = null,
    val ebitdaTtmGrowthPct: Double? = null,
    val ebitdaYoyGrowthPct: Double? = null,
    val operatingMarginPct: Double? = null,
    val netMarginPct: Double? = null,
    val ebitdaMarginPct: Double? = null,
    val lastUpdatedMillis: Long
)

@Serializable
data class LastViewedMarketSnapshot(
    val cachedAtMillis: Long = 0L,
    val activeTabName: String = GrowwScreenerTab.INTRADAY.name,
    val activeSavedScreenerId: String? = null,
    val activeTimeframeName: String = ChartTimeframe.M5.name,
    val indices: List<CachedMarketIndex> = emptyList(),
    val stocks: List<CachedDashboardStock> = emptyList()
) {
    fun resolvedTab(): GrowwScreenerTab =
        runCatching { GrowwScreenerTab.valueOf(activeTabName) }.getOrDefault(GrowwScreenerTab.INTRADAY)

    fun resolvedTimeframe(): ChartTimeframe =
        runCatching { ChartTimeframe.valueOf(activeTimeframeName) }.getOrDefault(ChartTimeframe.M5)

    fun toDomainIndices(): List<MarketIndex> = indices.map { idx ->
        MarketIndex(
            symbol = idx.symbol,
            displayName = idx.displayName,
            price = idx.price,
            previousClose = idx.previousClose,
            change = idx.change,
            changePercent = idx.changePercent,
            lastUpdatedMillis = idx.lastUpdatedMillis
        )
    }

    fun toDomainStocks(): List<IntradayStock> = stocks.map { row ->
        val category = runCatching { MarketCapCategory.valueOf(row.marketCapCategoryName) }
            .getOrDefault(MarketCapCategory.MID)
        val techRating = runCatching { ScoreRating.valueOf(row.technicalRatingName) }
            .getOrDefault(ScoreRating.NEUTRAL)
        val fundRating = runCatching { ScoreRating.valueOf(row.fundamentalRatingName) }
            .getOrDefault(ScoreRating.NEUTRAL)
        val signal = runCatching { IntradaySignal.valueOf(row.primarySignalName) }
            .getOrDefault(IntradaySignal.CONSOLIDATING)
        val fundamentals = FundamentalMetrics(
            qoqGrowthPct = row.qoqGrowthPct,
            qoqYoyGrowthPct = row.qoqYoyGrowthPct,
            ttmGrowthPct = row.ttmGrowthPct,
            yoyGrowthPct = row.yoyGrowthPct,
            peRatio = row.peRatio,
            roePct = row.roePct,
            salesQoqGrowthPct = row.salesQoqGrowthPct,
            salesQoqYoyGrowthPct = row.salesQoqYoyGrowthPct,
            salesTtmGrowthPct = row.salesTtmGrowthPct,
            salesYoyGrowthPct = row.salesYoyGrowthPct,
            profitQoqGrowthPct = row.profitQoqGrowthPct,
            profitQoqYoyGrowthPct = row.profitQoqYoyGrowthPct,
            profitTtmGrowthPct = row.profitTtmGrowthPct,
            profitYoyGrowthPct = row.profitYoyGrowthPct,
            epsQoqGrowthPct = row.epsQoqGrowthPct,
            epsQoqYoyGrowthPct = row.epsQoqYoyGrowthPct,
            epsTtmGrowthPct = row.epsTtmGrowthPct,
            epsYoyGrowthPct = row.epsYoyGrowthPct,
            ebitdaQoqGrowthPct = row.ebitdaQoqGrowthPct,
            ebitdaQoqYoyGrowthPct = row.ebitdaQoqYoyGrowthPct,
            ebitdaTtmGrowthPct = row.ebitdaTtmGrowthPct,
            ebitdaYoyGrowthPct = row.ebitdaYoyGrowthPct,
            operatingMarginPct = row.operatingMarginPct,
            netMarginPct = row.netMarginPct,
            ebitdaMarginPct = row.ebitdaMarginPct
        )
        val meta = StockMetadata(
            symbol = row.symbol,
            ticker = row.ticker,
            companyName = row.companyName,
            sector = row.sector,
            marketCapCategory = category,
            marketCapCr = row.marketCapCr,
            fundamentals = fundamentals,
            isGrowwMostBought = row.isGrowwMostBought,
            mostBoughtRank = row.mostBoughtRank,
            mtfLeverage = row.mtfLeverage,
            exchange = row.exchange
        )
        val eff52High = max(row.week52High, max(row.dayHigh, row.lastPrice))
        val eff52Low = min(row.week52Low, min(row.dayLow, row.lastPrice)).coerceAtLeast(0.01)
        val down52 = if (eff52High > 0.0) ((row.lastPrice - eff52High) / eff52High) * 100.0 else 0.0
        val up52 = if (eff52Low > 0.0) ((row.lastPrice - eff52Low) / eff52Low) * 100.0 else 0.0

        IntradayStock(
            metadata = meta,
            lastPrice = row.lastPrice,
            previousClose = row.previousClose,
            openPrice = row.openPrice,
            dayHigh = row.dayHigh,
            dayLow = row.dayLow,
            week52High = eff52High,
            week52Low = eff52Low,
            volume = row.volume,
            weekAvgVolume = row.weekAvgVolume,
            volumeVsWeekAvgPercent = row.volumeVsWeekAvgPercent,
            downFrom52WHighPercent = down52,
            upFrom52WLowPercent = up52,
            change = row.lastPrice - row.previousClose,
            changePercent = row.changePercent,
            candles = emptyList(),
            technicals = TechnicalSummary(
                rsi14 = row.rsi14,
                macdLine = row.macdLine,
                macdSignal = row.macdSignal,
                macdHistogram = row.macdHistogram,
                isMacdBullish = row.isMacdBullish,
                vwap = row.vwap,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = row.volumeRatio,
                pivots = TechnicalIndicators.computePivots(row.dayHigh, row.dayLow, row.previousClose),
                primarySignal = signal,
                technicalScore = row.technicalScore,
                technicalRating = techRating
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = fundamentals,
                fundamentalScore = row.fundamentalScore,
                fundamentalRating = fundRating
            ),
            lastUpdatedMillis = row.lastUpdatedMillis,
            isFromCache = true
        )
    }
}

/**
 * Dedicated Jetpack DataStore cache for the last viewed market dashboard snapshot (indices,
 * last viewed screener stocks, pinned watchlist stocks, and active tab/timeframe).
 *
 * Kept separate from `intraday_prefs` so market snapshot writes never contend with user
 * preference edits, enabling instant dashboard hydration on cold start or slow connections.
 */
class MarketDataCacheStore(private val context: Context) {

    private val fastStore = FastLocalStateStore(context)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun getCachedSnapshotSync(): LastViewedMarketSnapshot? = fastStore.getLastMarketSnapshot()

    private object Keys {
        val LAST_MARKET_SNAPSHOT_JSON = stringPreferencesKey("last_viewed_market_snapshot_json")
        val LAST_MARKET_CACHED_AT_MS = longPreferencesKey("last_viewed_market_cached_at_ms")
    }

    val cachedMarketSnapshot: Flow<LastViewedMarketSnapshot?> = context.marketCacheDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { prefs ->
            val raw = prefs[Keys.LAST_MARKET_SNAPSHOT_JSON]
            if (raw.isNullOrBlank()) {
                null
            } else {
                runCatching { json.decodeFromString<LastViewedMarketSnapshot>(raw) }.getOrNull()
            }
        }
        .flowOn(Dispatchers.IO)

    suspend fun saveLastViewedMarketData(
        indices: List<MarketIndex>,
        viewedStocks: List<IntradayStock>,
        watchlistStocks: List<IntradayStock>,
        activeTab: GrowwScreenerTab,
        activeSavedScreenerId: String?,
        activeTimeframe: ChartTimeframe,
        cachedAtMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        if (indices.isEmpty() && viewedStocks.isEmpty() && watchlistStocks.isEmpty()) return@withContext

        val combinedStocks = LinkedHashMap<String, IntradayStock>(MAX_CACHED_STOCKS + 32)
        for (stock in viewedStocks) {
            if (combinedStocks.size >= MAX_CACHED_STOCKS) break
            combinedStocks[stock.metadata.symbol] = stock
        }
        for (stock in watchlistStocks) {
            if (stock.metadata.symbol !in combinedStocks && combinedStocks.size < MAX_CACHED_STOCKS + 30) {
                combinedStocks[stock.metadata.symbol] = stock
            }
        }

        val snapshot = LastViewedMarketSnapshot(
            cachedAtMillis = cachedAtMillis,
            activeTabName = activeTab.name,
            activeSavedScreenerId = activeSavedScreenerId,
            activeTimeframeName = activeTimeframe.name,
            indices = indices.map { idx ->
                CachedMarketIndex(
                    symbol = idx.symbol,
                    displayName = idx.displayName,
                    price = idx.price,
                    previousClose = idx.previousClose,
                    change = idx.change,
                    changePercent = idx.changePercent,
                    lastUpdatedMillis = idx.lastUpdatedMillis
                )
            },
            stocks = combinedStocks.values.map { s ->
                val meta = s.metadata
                val fm = s.fundamentalSummary.metrics
                CachedDashboardStock(
                    symbol = meta.symbol,
                    ticker = meta.ticker,
                    companyName = meta.companyName,
                    sector = meta.sector,
                    exchange = meta.exchange,
                    marketCapCategoryName = meta.marketCapCategory.name,
                    marketCapCr = meta.marketCapCr,
                    isGrowwMostBought = meta.isGrowwMostBought,
                    mostBoughtRank = meta.mostBoughtRank,
                    mtfLeverage = meta.mtfLeverage,
                    lastPrice = s.lastPrice,
                    previousClose = s.previousClose,
                    openPrice = s.openPrice,
                    dayHigh = s.dayHigh,
                    dayLow = s.dayLow,
                    week52High = s.week52High,
                    week52Low = s.week52Low,
                    volume = s.volume,
                    weekAvgVolume = s.weekAvgVolume,
                    volumeVsWeekAvgPercent = s.volumeVsWeekAvgPercent,
                    changePercent = s.changePercent,
                    rsi14 = s.technicals.rsi14,
                    macdLine = s.technicals.macdLine,
                    macdSignal = s.technicals.macdSignal,
                    macdHistogram = s.technicals.macdHistogram,
                    isMacdBullish = s.technicals.isMacdBullish,
                    vwap = s.technicals.vwap,
                    volumeRatio = s.technicals.volumeRatio,
                    primarySignalName = s.technicals.primarySignal.name,
                    technicalScore = s.technicals.technicalScore,
                    technicalRatingName = s.technicals.technicalRating.name,
                    fundamentalScore = s.fundamentalSummary.fundamentalScore,
                    fundamentalRatingName = s.fundamentalSummary.fundamentalRating.name,
                    qoqGrowthPct = fm.qoqGrowthPct,
                    qoqYoyGrowthPct = fm.qoqYoyGrowthPct,
                    ttmGrowthPct = fm.ttmGrowthPct,
                    yoyGrowthPct = fm.yoyGrowthPct,
                    peRatio = fm.peRatio,
                    roePct = fm.roePct,
                    salesQoqGrowthPct = fm.salesQoqGrowthPct,
                    salesQoqYoyGrowthPct = fm.salesQoqYoyGrowthPct,
                    salesTtmGrowthPct = fm.salesTtmGrowthPct,
                    salesYoyGrowthPct = fm.salesYoyGrowthPct,
                    profitQoqGrowthPct = fm.profitQoqGrowthPct,
                    profitQoqYoyGrowthPct = fm.profitQoqYoyGrowthPct,
                    profitTtmGrowthPct = fm.profitTtmGrowthPct,
                    profitYoyGrowthPct = fm.profitYoyGrowthPct,
                    epsQoqGrowthPct = fm.epsQoqGrowthPct,
                    epsQoqYoyGrowthPct = fm.epsQoqYoyGrowthPct,
                    epsTtmGrowthPct = fm.epsTtmGrowthPct,
                    epsYoyGrowthPct = fm.epsYoyGrowthPct,
                    ebitdaQoqGrowthPct = fm.ebitdaQoqGrowthPct,
                    ebitdaQoqYoyGrowthPct = fm.ebitdaQoqYoyGrowthPct,
                    ebitdaTtmGrowthPct = fm.ebitdaTtmGrowthPct,
                    ebitdaYoyGrowthPct = fm.ebitdaYoyGrowthPct,
                    operatingMarginPct = fm.operatingMarginPct,
                    netMarginPct = fm.netMarginPct,
                    ebitdaMarginPct = fm.ebitdaMarginPct,
                    lastUpdatedMillis = s.lastUpdatedMillis
                )
            }
        )

        fastStore.saveLastMarketSnapshot(snapshot)
        val encoded = json.encodeToString(snapshot)
        context.marketCacheDataStore.edit { prefs ->
            prefs[Keys.LAST_MARKET_SNAPSHOT_JSON] = encoded
            prefs[Keys.LAST_MARKET_CACHED_AT_MS] = cachedAtMillis
        }
    }

    companion object {
        const val MAX_CACHED_STOCKS = 120
    }
}
