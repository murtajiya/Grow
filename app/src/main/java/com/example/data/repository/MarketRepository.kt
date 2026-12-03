package com.example.data.repository

import android.util.Log
import com.example.data.local.CachedChartCandlesEntity
import com.example.data.local.CachedScreenerResultEntity
import com.example.data.local.CachedWatchlistEntity
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.OfflineCacheDao
import com.example.data.local.SerializableCandle
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.remote.ChartResult
import com.example.data.remote.NetworkModule
import com.example.data.remote.ScannerColumns
import com.example.data.remote.TradingViewFilter
import com.example.data.remote.TradingViewGlobalScannerApi
import com.example.data.remote.TradingViewScanRequest
import com.example.data.remote.TradingViewScanRow
import com.example.data.remote.TradingViewScannerApi
import com.example.data.remote.TradingViewSymbols
import com.example.data.remote.YahooFinanceApi
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.indicator.FundamentalScorer
import com.example.domain.indicator.MovingAverageBitmask
import com.example.domain.indicator.ReturnScoreCalculator
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.model.ChartCandleInterval
import com.example.domain.model.ChartPeriodTimeframe
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketIndex
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.util.EnumMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

sealed interface MarketSyncResult {
    data object LiveSuccess : MarketSyncResult
    data class PartialOrCached(val message: String) : MarketSyncResult
    data class Error(val message: String) : MarketSyncResult
}

data class PeriodChartData(
    val period: ChartPeriodTimeframe,
    val candles: List<OhlcCandle>,
    val previousClose: Double,
    val fetchedAtMillis: Long,
    val isFromCache: Boolean
)

class MarketRepository(
    private val api: YahooFinanceApi,
    private val dao: StockSnapshotDao,
    private val fallbackApi: YahooFinanceApi = NetworkModule.yahooFinanceFallbackApi,
    private val scannerApi: TradingViewScannerApi = NetworkModule.tradingViewScannerApi,
    private val offlineCacheDao: OfflineCacheDao? = null,
    private val globalScannerApi: TradingViewGlobalScannerApi = NetworkModule.tradingViewGlobalScannerApi
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val repoScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> }
    )

    private data class CachedDomainEntry(
        val entity: StockSnapshotEntity,
        val isFromCache: Boolean,
        val domain: IntradayStock
    )

    private val cacheLock = Any()
    private val domainCache = HashMap<String, CachedDomainEntry>(6000)
    private val decodedCandleCache = HashMap<String, Pair<String, List<OhlcCandle>>>(512)

    private val chartCacheLock = Any()
    private val chartPeriodCache = object : LinkedHashMap<String, PeriodChartData>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PeriodChartData>?): Boolean {
            return size > 48
        }
    }
    private val inFlightChartRequests = ConcurrentHashMap<String, CompletableDeferred<Result<PeriodChartData>>>()
    private val resolvedYahooSymbolCache = ConcurrentHashMap<String, String>()

    private data class IndexFeedMeta(
        val isDelayed: Boolean,
        val delayMinutes: Int,
        val dataSource: String
    )
    private val indexFeedMetaBySymbol = ConcurrentHashMap<String, IndexFeedMeta>()
    private val fastSymbolCache = ConcurrentHashMap<String, Pair<Long, IntradayStock>>()
    private val inFlightFastSymbols = ConcurrentHashMap<String, CompletableDeferred<List<IntradayStock>>>()
    @Volatile
    private var lastFullScanMillis: Long = 0L

    private val sharedLiveStocks: Flow<List<IntradayStock>> = dao.observeAllStocks()
        .map { entities -> buildDomainList(entities, isFromCache = false) }
        .flowOn(Dispatchers.Default)
        .catch { emit(emptyList()) }
        .shareIn(
            scope = repoScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L, replayExpirationMillis = 0L),
            replay = 1
        )

    private fun buildDomainList(
        entities: List<StockSnapshotEntity>,
        isFromCache: Boolean
    ): List<IntradayStock> {
        if (entities.isEmpty()) {
            synchronized(cacheLock) {
                domainCache.clear()
                decodedCandleCache.clear()
            }
            return emptyList()
        }
        val dedupedEntities = ExchangeDeduplicator.deduplicateEntities(entities)
        val seenSymbols = HashSet<String>(dedupedEntities.size * 4 / 3 + 16)
        val result = ArrayList<IntradayStock>(dedupedEntities.size)
        val pendingDomainBuilds = ArrayList<Pair<StockSnapshotEntity, StockMetadata>>()

        synchronized(cacheLock) {
            for (i in dedupedEntities.indices) {
                val entity = dedupedEntities[i]
                seenSymbols.add(entity.symbol)
                val cached = domainCache[entity.symbol]
                if (cached != null && cached.isFromCache == isFromCache && cached.entity == entity) {
                    result.add(cached.domain)
                } else {
                    pendingDomainBuilds.add(entity to resolveMetadata(entity))
                }
            }
        }

        if (pendingDomainBuilds.isNotEmpty()) {
            val newlyBuilt = ArrayList<Pair<StockSnapshotEntity, IntradayStock>>(pendingDomainBuilds.size)
            for ((entity, meta) in pendingDomainBuilds) {
                val built = entity.toDomain(meta, isFromCache)
                newlyBuilt.add(entity to built)
                result.add(built)
            }
            synchronized(cacheLock) {
                for ((entity, built) in newlyBuilt) {
                    domainCache[entity.symbol] = CachedDomainEntry(entity, isFromCache, built)
                }
            }
        }

        synchronized(cacheLock) {
            if (domainCache.size > seenSymbols.size + 64) {
                val it = domainCache.keys.iterator()
                while (it.hasNext()) {
                    if (it.next() !in seenSymbols) it.remove()
                }
            }
            if (decodedCandleCache.size > 256) {
                val it = decodedCandleCache.keys.iterator()
                while (it.hasNext() && decodedCandleCache.size > 192) {
                    val key = it.next()
                    val sym = key.substringBefore('|')
                    if (sym !in seenSymbols || decodedCandleCache.size > 192) it.remove()
                }
            }
        }
        result.sortByDescending { it.metadata.marketCapCr }
        return com.example.domain.indicator.MarginScoreCalculator.enrichStocksWithMarginScores(result)
    }

    fun observeIndices(): Flow<List<MarketIndex>> {
        return dao.observeAllIndices().map { entities ->
            val order = MarketUniverse.indices.mapIndexed { i, spec -> spec.symbol to i }.toMap()
            val now = System.currentTimeMillis()
            val marketOpen = com.example.util.MarketHoursUtil.isIndianMarketOpen(now)
            entities.map { entity ->
                toDomainMarketIndex(entity, now, marketOpen)
            }.sortedBy { order[it.symbol] ?: Int.MAX_VALUE }
        }.catch { emit(emptyList()) }
    }

    private fun toDomainMarketIndex(
        entity: IndexSnapshotEntity,
        nowMillis: Long,
        marketOpen: Boolean
    ): MarketIndex {
        val meta = indexFeedMetaBySymbol[entity.symbol]
        val ageMillis = (nowMillis - entity.lastUpdatedMillis).coerceAtLeast(0L)
        val staleDuringMarket = marketOpen && (entity.lastUpdatedMillis <= 0L || ageMillis >= 90_000L)
        val effectiveDelayed = (meta?.isDelayed == true) || staleDuringMarket
        val effectiveDelayMin = when {
            meta != null && meta.delayMinutes > 0 -> meta.delayMinutes
            staleDuringMarket -> ((ageMillis / 60_000L).toInt()).coerceAtLeast(1)
            else -> 0
        }
        return MarketIndex(
            symbol = entity.symbol,
            displayName = entity.displayName,
            price = entity.price,
            previousClose = entity.previousClose,
            change = entity.change,
            changePercent = entity.changePercent,
            lastUpdatedMillis = entity.lastUpdatedMillis,
            isDelayed = effectiveDelayed,
            delayMinutes = effectiveDelayMin,
            dataSource = meta?.dataSource.orEmpty()
        )
    }

    fun observeStocks(isOfflineSnapshot: Boolean = false): Flow<List<IntradayStock>> {
        if (!isOfflineSnapshot) return sharedLiveStocks
        return dao.observeAllStocks().map { entities ->
            buildDomainList(entities, isFromCache = true)
        }.flowOn(Dispatchers.Default)
            .catch { emit(emptyList()) }
    }

    fun observeStock(symbol: String, isOfflineSnapshot: Boolean = false): Flow<IntradayStock?> {
        val snapshotFlow = dao.observeStock(symbol).map { entity ->
            if (entity == null) return@map null
            val cached = synchronized(cacheLock) { domainCache[entity.symbol] }
            if (cached != null && cached.isFromCache == isOfflineSnapshot && cached.entity == entity) {
                cached.domain
            } else {
                val rawBuilt = entity.toDomain(resolveMetadata(entity), isOfflineSnapshot)
                val built = if (rawBuilt.marginSummary.hasData) {
                    rawBuilt
                } else {
                    rawBuilt.copy(
                        marginSummary = com.example.domain.indicator.MarginScoreCalculator.evaluate(
                            fundamentals = rawBuilt.metadata.fundamentals
                        )
                    )
                }
                synchronized(cacheLock) {
                    domainCache[entity.symbol] = CachedDomainEntry(entity, isOfflineSnapshot, built)
                }
                built
            }
        }
        val cacheDao = offlineCacheDao ?: return snapshotFlow.flowOn(Dispatchers.Default)
        return combine(snapshotFlow, cacheDao.observeCachedWatchlist()) { snapshot, cachedRows ->
            snapshot ?: cachedRows.firstOrNull { it.symbol == symbol }?.toDomain()
        }.flowOn(Dispatchers.Default)
    }

    suspend fun cacheWatchlistStocks(
        stocks: List<IntradayStock>,
        pinnedSymbols: Set<String>
    ) = withContext(Dispatchers.IO) {
        val cacheDao = offlineCacheDao ?: return@withContext
        val bySymbol = stocks.associateBy { it.metadata.symbol }
        val existingCached = cacheDao.getCachedWatchlistOnce().associateBy { it.symbol }
        val now = System.currentTimeMillis()
        val entities = pinnedSymbols.mapNotNull { sym ->
            val s = bySymbol[sym]
            if (s != null) {
                CachedWatchlistEntity(
                    symbol = s.metadata.symbol,
                    ticker = s.metadata.ticker,
                    companyName = s.metadata.companyName,
                    exchange = s.metadata.exchange,
                    sector = s.metadata.sector,
                    marketCapCr = s.metadata.marketCapCr,
                    lastPrice = s.lastPrice,
                    previousClose = s.previousClose,
                    changePercent = s.changePercent,
                    volume = s.volume,
                    weekAvgVolume = s.weekAvgVolume,
                    volumeVsWeekAvgPercent = s.volumeVsWeekAvgPercent,
                    dayHigh = s.dayHigh,
                    dayLow = s.dayLow,
                    openPrice = s.openPrice,
                    week52High = s.week52High,
                    week52Low = s.week52Low,
                    technicalScore = s.technicals.technicalScore,
                    technicalRatingName = s.technicals.technicalRating.name,
                    fundamentalScore = s.fundamentalSummary.fundamentalScore,
                    fundamentalRatingName = s.fundamentalSummary.fundamentalRating.name,
                    signalName = s.technicals.primarySignal.name,
                    rsi14 = s.technicals.rsi14,
                    vwap = s.technicals.vwap,
                    isMacdBullish = s.technicals.isMacdBullish,
                    syncedAtMillis = max(s.lastUpdatedMillis, now)
                )
            } else {
                existingCached[sym]
            }
        }
        cacheDao.replaceWatchlist(entities)
    }

    fun observeCachedWatchlistStocks(): Flow<List<IntradayStock>> {
        val cacheDao = offlineCacheDao ?: return flowOf(emptyList())
        return cacheDao.observeCachedWatchlist().map { rows ->
            rows.map { it.toDomain() }
        }.flowOn(Dispatchers.Default)
            .catch { emit(emptyList()) }
    }

    suspend fun cacheScreenerResult(
        screenerKey: String,
        screenerTitle: String,
        timeframe: ChartTimeframe,
        matchedStocks: List<IntradayStock>,
        totalUniverseCount: Int,
        filterSummary: String
    ) = withContext(Dispatchers.IO) {
        val cacheDao = offlineCacheDao ?: return@withContext
        val csv = matchedStocks.asSequence()
            .map { it.metadata.symbol }
            .take(500)
            .joinToString(",")
        cacheDao.upsertScreenerResult(
            CachedScreenerResultEntity(
                screenerKey = screenerKey,
                screenerTitle = screenerTitle,
                timeframeName = timeframe.name,
                symbolsCsv = csv,
                totalMatchedCount = matchedStocks.size,
                totalUniverseCount = totalUniverseCount,
                filterSummary = filterSummary,
                syncedAtMillis = System.currentTimeMillis()
            )
        )
    }

    fun observeLatestCachedScreenerResult(): Flow<CachedScreenerResultEntity?> {
        return offlineCacheDao?.observeLatestScreenerResult() ?: flowOf(null)
    }

    fun observeCachedScreenerResult(screenerKey: String): Flow<CachedScreenerResultEntity?> {
        return offlineCacheDao?.observeScreenerResult(screenerKey) ?: flowOf(null)
    }

    private fun CachedWatchlistEntity.toDomain(): IntradayStock {
        val curated = MarketUniverse.findMetadata(symbol, ticker)
        val fundamentals = curated?.fundamentals ?: FundamentalMetrics(
            qoqGrowthPct = 0.0,
            qoqYoyGrowthPct = 0.0,
            ttmGrowthPct = 0.0,
            yoyGrowthPct = 0.0,
            peRatio = 20.0,
            roePct = 14.0
        )
        val category = curated?.marketCapCategory ?: when {
            marketCapCr >= 20_000L -> MarketCapCategory.LARGE
            marketCapCr >= 5_000L -> MarketCapCategory.MID
            else -> MarketCapCategory.SMALL
        }
        val dynamicMtf = resolveDynamicMtfLeverage(
            curatedMtf = curated?.mtfLeverage,
            marketCapCr = marketCapCr,
            lastPrice = lastPrice,
            volume = volume,
            effectiveAvgVol = weekAvgVolume
        )
        val dynamicMostBought = resolveDynamicMostBought(
            curatedMostBought = curated?.isGrowwMostBought == true,
            marketCapCr = marketCapCr,
            lastPrice = lastPrice,
            previousClose = previousClose,
            volume = volume,
            effectiveAvgVol = weekAvgVolume
        )
        val meta = StockMetadata(
            symbol = symbol,
            ticker = ticker,
            companyName = companyName,
            sector = sector,
            marketCapCategory = category,
            marketCapCr = marketCapCr,
            fundamentals = fundamentals,
            isGrowwMostBought = dynamicMostBought,
            mostBoughtRank = curated?.mostBoughtRank ?: Int.MAX_VALUE,
            mtfLeverage = dynamicMtf,
            exchange = exchange
        )
        val techRating = runCatching { ScoreRating.valueOf(technicalRatingName) }.getOrDefault(ScoreRating.NEUTRAL)
        val fundRating = runCatching { ScoreRating.valueOf(fundamentalRatingName) }.getOrDefault(ScoreRating.NEUTRAL)
        val signal = runCatching { IntradaySignal.valueOf(signalName) }.getOrDefault(IntradaySignal.CONSOLIDATING)
        val eff52High = max(week52High, max(dayHigh, lastPrice))
        val eff52Low = min(week52Low, min(dayLow, lastPrice)).coerceAtLeast(0.01)
        val down52 = if (eff52High > 0.0) ((lastPrice - eff52High) / eff52High) * 100.0 else 0.0
        val up52 = if (eff52Low > 0.0) ((lastPrice - eff52Low) / eff52Low) * 100.0 else 0.0
        return IntradayStock(
            metadata = meta,
            lastPrice = lastPrice,
            previousClose = previousClose,
            openPrice = openPrice,
            dayHigh = dayHigh,
            dayLow = dayLow,
            week52High = eff52High,
            week52Low = eff52Low,
            volume = volume,
            weekAvgVolume = weekAvgVolume,
            volumeVsWeekAvgPercent = volumeVsWeekAvgPercent,
            downFrom52WHighPercent = down52,
            upFrom52WLowPercent = up52,
            change = lastPrice - previousClose,
            changePercent = changePercent,
            candles = emptyList(),
            technicals = TechnicalSummary(
                rsi14 = rsi14,
                macdLine = if (isMacdBullish) 0.5 else -0.5,
                macdSignal = 0.0,
                macdHistogram = if (isMacdBullish) 0.5 else -0.5,
                isMacdBullish = isMacdBullish,
                vwap = vwap,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = (1.0 + volumeVsWeekAvgPercent / 100.0).coerceAtLeast(0.1),
                pivots = TechnicalIndicators.computePivots(dayHigh, dayLow, previousClose),
                primarySignal = signal,
                technicalScore = technicalScore,
                technicalRating = techRating
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = fundamentals,
                fundamentalScore = fundamentalScore,
                fundamentalRating = fundRating
            ),
            lastUpdatedMillis = syncedAtMillis,
            isFromCache = true,
            returnSummary = ReturnScoreCalculator.evaluate(
                return1D = changePercent,
                return1W = null,
                return1M = null,
                return3M = null,
                return6M = null,
                return1Y = null,
                return5Y = null
            )
        )
    }

    suspend fun refreshMarket(
        timeframe: ChartTimeframe = ChartTimeframe.M5,
        liveQuoteOnly: Boolean = false,
        priorityQuoteOnly: Boolean = false,
        prioritySymbols: Set<String> = emptySet()
    ): MarketSyncResult = withContext(Dispatchers.IO) {
        val semaphore = Semaphore(8)
        val now = System.currentTimeMillis()
        val existingBySymbol = runCatching { dao.getAllStocksOnce() }
            .getOrDefault(emptyList())
            .associateBy { it.symbol }

        val indicesDeferred = async {
            val indexEntities = fetchRealTimeIndices(semaphore = semaphore, now = now)
            if (indexEntities.isNotEmpty()) {
                dao.upsertIndices(indexEntities)
            }
            indexEntities
        }

        val canUseFastLiveQuotes = liveQuoteOnly &&
            existingBySymbol.isNotEmpty() &&
            lastFullScanMillis > 0L &&
            (now - lastFullScanMillis) < FULL_SCAN_INTERVAL_MS

        if (canUseFastLiveQuotes) {
            val fastMerged = if (priorityQuoteOnly) {
                scanPriorityLiveQuoteUpdates(
                    timeframe = timeframe,
                    existingBySymbol = existingBySymbol,
                    prioritySymbols = prioritySymbols,
                    nowMillis = now
                )
            } else {
                scanFastLiveQuoteUpdates(
                    timeframe = timeframe,
                    existingBySymbol = existingBySymbol,
                    nowMillis = now
                )
            }
            if (fastMerged.isNotEmpty()) {
                upsertDifferential(existingBySymbol, fastMerged)
                withTimeoutOrNull(5_000L) { indicesDeferred.await() }
                return@withContext MarketSyncResult.LiveSuccess
            }
            withTimeoutOrNull(5_000L) { indicesDeferred.await() }
        }

        val scannedStocks = scanAllNseBseStocks(
            timeframe = timeframe,
            nowMillis = now,
            onFirstPageReady = if (existingBySymbol.isEmpty()) {
                { firstPage ->
                    if (firstPage.isNotEmpty()) {
                        firstPage.chunked(500).forEach { batch -> dao.upsertStocks(batch) }
                    }
                }
            } else null
        )
        withTimeoutOrNull(5_000L) { indicesDeferred.await() }

        if (scannedStocks.isNotEmpty()) {
            lastFullScanMillis = now
            val mergedStocks = scannedStocks.map { fresh ->
                val existing = existingBySymbol[fresh.symbol]
                if (existing != null &&
                    (existing.candlesJson.length > 4 ||
                        existing.intradayCandlesJson.length > 4 ||
                        existing.dailyCandlesJson.length > 4)
                ) {
                    fresh.copy(
                        candlesJson = existing.candlesJson,
                        intradayCandlesJson = existing.intradayCandlesJson,
                        dailyCandlesJson = existing.dailyCandlesJson,
                        dailySyncedMillis = existing.dailySyncedMillis
                    )
                } else {
                    fresh
                }
            }
            val freshKeys = mergedStocks.mapTo(HashSet(mergedStocks.size * 2)) { it.symbol }
            val hasStaleSymbols = existingBySymbol.keys.any { it !in freshKeys }
            if (hasStaleSymbols) {
                dao.replaceAllStocks(mergedStocks)
            } else {
                upsertDifferential(existingBySymbol, mergedStocks)
            }
            return@withContext MarketSyncResult.LiveSuccess
        }

        // Fallback to curated NSE Yahoo feed if the bulk NSE+BSE scanner cannot be reached
        val fallbackLoaded = refreshViaYahooFallback(timeframe, semaphore, now)
        when {
            fallbackLoaded > 0 -> MarketSyncResult.PartialOrCached(
                "Full NSE/BSE scanner unreachable; loaded $fallbackLoaded core NSE stocks."
            )
            else -> MarketSyncResult.Error(
                "Unable to reach live NSE/BSE feed. Showing cached data if available."
            )
        }
    }

    /**
     * Instant non-blocking synchronous read of cached quotes for a targeted set of symbols
     * (stale-while-revalidate layer for Portfolio / Watchlist screens).
     */
    fun getCachedStocksForSymbols(symbols: Set<String>): List<IntradayStock> {
        if (symbols.isEmpty()) return emptyList()
        val results = LinkedHashMap<String, IntradayStock>(symbols.size * 2)
        val requestedUpper = symbols.mapTo(HashSet(symbols.size * 2)) { it.trim().uppercase() }
        val requestedTickers = symbols.mapTo(HashSet(symbols.size * 2)) {
            ExchangeDeduplicator.normalizeTicker(it, it)
        }

        fastSymbolCache.forEach { (sym, entry) ->
            val stock = entry.second
            val upper = sym.uppercase()
            val ticker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, upper)
            if (upper in requestedUpper || (ticker.isNotEmpty() && ticker in requestedTickers)) {
                results[upper] = stock
            }
        }

        synchronized(cacheLock) {
            domainCache.forEach { (sym, entry) ->
                val upper = sym.uppercase()
                val stock = entry.domain
                val ticker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, upper)
                if (upper in requestedUpper || (ticker.isNotEmpty() && ticker in requestedTickers)) {
                    val existing = results[upper]
                    if (existing == null || stock.lastUpdatedMillis > existing.lastUpdatedMillis) {
                        results[upper] = stock
                    }
                }
            }
        }
        return results.values.toList()
    }

    /**
     * Ultra-fast batched real-time quote & multi-timeframe indicator refresh for a targeted set of
     * symbols (such as Portfolio holdings). Uses stale-while-revalidate caching, deduplicated
     * in-flight calls, and parallel batched TradingView requests so prices and technical/fundamental
     * indicators update in ~150-300ms without scanning the entire 5,000+ stock universe.
     */
    suspend fun refreshSymbolsFast(
        symbols: Set<String>,
        timeframe: ChartTimeframe = ChartTimeframe.M5,
        forceRefresh: Boolean = false
    ): List<IntradayStock> = withContext(Dispatchers.IO) {
        val normalizedSymbols = symbols.asSequence()
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        if (normalizedSymbols.isEmpty()) return@withContext emptyList()

        val now = System.currentTimeMillis()
        val ttlMs = if (com.example.util.MarketHoursUtil.isIndianMarketOpen(now)) {
            PORTFOLIO_FAST_OPEN_TTL_MS
        } else {
            PORTFOLIO_FAST_CLOSED_TTL_MS
        }

        if (!forceRefresh) {
            val cachedAllFresh = ArrayList<IntradayStock>(normalizedSymbols.size)
            var allFresh = true
            for (sym in normalizedSymbols) {
                val cached = fastSymbolCache[sym]
                if (cached != null && (now - cached.first) < ttlMs) {
                    cachedAllFresh.add(cached.second)
                } else {
                    allFresh = false
                    break
                }
            }
            if (allFresh && cachedAllFresh.isNotEmpty()) {
                return@withContext cachedAllFresh
            }
        }

        val batchKey = normalizedSymbols.sorted().joinToString(",") + "|${timeframe.name}"
        if (!forceRefresh) {
            inFlightFastSymbols[batchKey]?.let { existingDeferred ->
                return@withContext runCatching { existingDeferred.await() }
                    .getOrElse { getCachedStocksForSymbols(symbols) }
            }
        }

        val deferred = CompletableDeferred<List<IntradayStock>>()
        val previousInFlight = inFlightFastSymbols.putIfAbsent(batchKey, deferred)
        if (previousInFlight != null && !forceRefresh) {
            return@withContext runCatching { previousInFlight.await() }
                .getOrElse { getCachedStocksForSymbols(symbols) }
        }

        try {
            // Query Room only for the requested symbols (plus NSE/BSE counterpart) for O(k) lookup
            val lookupSymbols = normalizedSymbols.flatMap { sym ->
                val base = sym.substringBefore('.')
                when {
                    sym.endsWith(".NS") -> listOf(sym, "$base.BO")
                    sym.endsWith(".BO") -> listOf(sym, "$base.NS")
                    else -> listOf("$base.NS", "$base.BO", sym)
                }
            }.distinct()

            val existingEntities = lookupSymbols.chunked(250).flatMap { chunk ->
                runCatching { dao.getStocksBySymbols(chunk) }.getOrDefault(emptyList())
            }
            val existingBySymbol = existingEntities.associateBy { it.symbol.uppercase() }
            val existingByTicker = existingEntities.associateBy {
                ExchangeDeduplicator.normalizeTicker(it.symbol.substringBefore('.'), it.symbol)
            }

            val existingTickersToFastRefresh = LinkedHashSet<String>()
            val missingTickersForFullFetch = LinkedHashSet<String>()

            for (sym in normalizedSymbols) {
                val ticker = ExchangeDeduplicator.normalizeTicker(sym, sym)
                val existing = existingBySymbol[sym] ?: existingByTicker[ticker]
                val tvTicker = toTradingViewTicker(existing?.symbol ?: sym)
                if (tvTicker != null) {
                    if (existing != null) {
                        existingTickersToFastRefresh.add(tvTicker)
                    } else {
                        missingTickersForFullFetch.add(tvTicker)
                    }
                }
            }

            val updatedEntities = coroutineScope {
                val fastJobs = existingTickersToFastRefresh.chunked(100).map { batch ->
                    async {
                        val rows = runCatching {
                            withTimeoutOrNull(4_500L) {
                                scannerApi.scanIndiaStocks(
                                    TradingViewScanRequest(
                                        filter = emptyList(),
                                        symbols = TradingViewSymbols(tickers = batch),
                                        columns = ScannerColumns.LiveFast.columns,
                                        range = listOf(0, batch.size)
                                    )
                                )
                            }
                        }.getOrNull()?.data.orEmpty()
                        rows.mapNotNull { row ->
                            mergeFastLiveRow(row, existingBySymbol, timeframe, now)
                        }
                    }
                }

                val fullJobs = missingTickersForFullFetch.chunked(100).map { batch ->
                    async {
                        val rows = runCatching {
                            withTimeoutOrNull(5_500L) {
                                scannerApi.scanIndiaStocks(
                                    TradingViewScanRequest(
                                        filter = emptyList(),
                                        symbols = TradingViewSymbols(tickers = batch),
                                        columns = ScannerColumns.all,
                                        range = listOf(0, batch.size)
                                    )
                                )
                            }
                        }.getOrNull()?.data.orEmpty()
                        rows.mapNotNull { row ->
                            row.toStockSnapshotEntity(timeframe, now)
                        }
                    }
                }

                ExchangeDeduplicator.deduplicateEntities(
                    (fastJobs + fullJobs).awaitAll().flatten()
                )
            }

            val domainStocks = if (updatedEntities.isNotEmpty()) {
                val built = updatedEntities.map { entity ->
                    val meta = resolveMetadata(entity)
                    val stock = entity.toDomain(meta, isFromCache = false)
                    fastSymbolCache[entity.symbol.uppercase()] = now to stock
                    entity to stock
                }
                synchronized(cacheLock) {
                    for ((entity, stock) in built) {
                        domainCache[entity.symbol] = CachedDomainEntry(entity, false, stock)
                    }
                }
                // Persist changed rows differentially in background without blocking UI updates
                repoScope.launch(Dispatchers.IO) {
                    runCatching { upsertDifferential(existingBySymbol, updatedEntities) }
                }
                built.map { it.second }
            } else {
                getCachedStocksForSymbols(symbols)
            }

            deferred.complete(domainStocks)
            domainStocks
        } catch (e: CancellationException) {
            deferred.cancel(e)
            throw e
        } catch (e: Exception) {
            val fallback = getCachedStocksForSymbols(symbols)
            deferred.complete(fallback)
            fallback
        } finally {
            inFlightFastSymbols.remove(batchKey, deferred)
        }
    }

    private fun toTradingViewTicker(symbol: String): String? {
        val clean = symbol.trim().uppercase()
        if (clean.isEmpty()) return null
        return when {
            clean.startsWith("NSE:") || clean.startsWith("BSE:") -> clean
            clean.endsWith(".NS") -> "NSE:${clean.removeSuffix(".NS")}"
            clean.endsWith(".BO") -> "BSE:${clean.removeSuffix(".BO")}"
            else -> "NSE:$clean"
        }
    }

    /**
     * Lightweight real-time index sync entry point so NIFTY 50, SENSEX, BANK NIFTY, and INDIA VIX
     * stay synchronized with live NSE/BSE feeds independently of heavy full-universe stock scans.
     */
    suspend fun refreshIndicesNow(): List<MarketIndex> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val semaphore = Semaphore(4)
        val entities = fetchRealTimeIndices(semaphore = semaphore, now = now)
        if (entities.isNotEmpty()) {
            dao.upsertIndices(entities)
        }
        val marketOpen = com.example.util.MarketHoursUtil.isIndianMarketOpen(now)
        entities.map { entity -> toDomainMarketIndex(entity, now, marketOpen) }
    }

    /**
     * Fetches real-time quotes for the 12 official NSE sectoral indices using TradingView Global
     * Scanner (`global/scan`) with Yahoo Finance (`1m/1d`) fallback for any missing index.
     * Never injects dummy values; indices without live exchange quotes are omitted from the map.
     */
    suspend fun fetchNseSectoralIndices(): Map<String, MarketIndex> = withContext(Dispatchers.IO) {
        data class SectorSpec(
            val displayName: String,
            val tvTickers: List<String>,
            val yahooSymbol: String
        )
        val specs = listOf(
            SectorSpec("NIFTY BANK", listOf("NSE:BANKNIFTY"), "^NSEBANK"),
            SectorSpec("NIFTY IT", listOf("NSE:CNXIT"), "^CNXIT"),
            SectorSpec("NIFTY AUTO", listOf("NSE:CNXAUTO"), "^CNXAUTO"),
            SectorSpec("NIFTY FMCG", listOf("NSE:CNXFMCG"), "^CNXFMCG"),
            SectorSpec("NIFTY PHARMA", listOf("NSE:CNXPHARMA"), "^CNXPHARMA"),
            SectorSpec("NIFTY METAL", listOf("NSE:CNXMETAL"), "^CNXMETAL"),
            SectorSpec("NIFTY REALTY", listOf("NSE:CNXREALTY"), "^CNXREALTY"),
            SectorSpec("NIFTY ENERGY", listOf("NSE:CNXENERGY"), "^CNXENERGY"),
            SectorSpec("NIFTY PSU BANK", listOf("NSE:CNXPSUBANK"), "^CNXPSUBANK"),
            SectorSpec("NIFTY FIN SERVICE", listOf("NSE:CNXFINANCE", "NSE:FINNIFTY"), "^CNXFIN"),
            SectorSpec("NIFTY MEDIA", listOf("NSE:CNXMEDIA"), "^CNXMEDIA"),
            SectorSpec("NIFTY OIL & GAS", listOf("NSE:NIFTY_OIL_AND_GAS", "NSE:CNXOILGAS"), "^CNXOILGAS")
        )
        val now = System.currentTimeMillis()
        val tickerToSpec = LinkedHashMap<String, SectorSpec>()
        for (spec in specs) {
            for (t in spec.tvTickers) {
                tickerToSpec[t] = spec
            }
        }

        val resolved = LinkedHashMap<String, MarketIndex>()
        withTimeoutOrNull(4_500L) {
            runCatching {
                val req = TradingViewScanRequest(
                    filter = emptyList(),
                    markets = listOf("global"),
                    symbols = TradingViewSymbols(tickers = tickerToSpec.keys.toList()),
                    columns = listOf("name", "close", "change", "change_abs", "update_mode"),
                    range = listOf(0, tickerToSpec.size)
                )
                val resp = globalScannerApi.scanGlobalSymbols(req)
                for (row in resp.data.orEmpty()) {
                    val tvSym = row.s?.trim()?.uppercase() ?: continue
                    val spec = tickerToSpec[tvSym] ?: continue
                    if (spec.displayName in resolved) continue
                    val cols = row.d ?: continue
                    val close = cols.num(1)?.takeIf { it.isFinite() && it > 0.0 } ?: continue
                    val pctCol = cols.num(2)?.takeIf { it.isFinite() }
                    val absCol = cols.num(3)?.takeIf { it.isFinite() }
                    val updateMode = cols.str(4)?.trim()?.lowercase().orEmpty()
                    val (isDelayed, delayMins) = parseTradingViewDelay(updateMode)
                    val change = when {
                        absCol != null -> absCol
                        pctCol != null && pctCol > -99.9 -> close - (close / (1.0 + pctCol / 100.0))
                        else -> 0.0
                    }
                    val prevClose = (close - change).takeIf { it > 0.0 } ?: close
                    val pct = when {
                        pctCol != null -> pctCol
                        prevClose > 0.0 -> (change / prevClose) * 100.0
                        else -> 0.0
                    }
                    resolved[spec.displayName] = MarketIndex(
                        symbol = spec.yahooSymbol,
                        displayName = spec.displayName,
                        price = close,
                        previousClose = prevClose,
                        change = change,
                        changePercent = pct,
                        lastUpdatedMillis = now,
                        isDelayed = isDelayed,
                        delayMinutes = delayMins,
                        dataSource = "NSE / TradingView"
                    )
                }
            }
        }

        val missing = specs.filter { it.displayName !in resolved }
        if (missing.isNotEmpty()) {
            val semaphore = Semaphore(4)
            coroutineScope {
                missing.map { spec ->
                    async {
                        semaphore.withPermit {
                            val result = withTimeoutOrNull(3_000L) {
                                fetchChartWithFallback(
                                    symbol = spec.yahooSymbol,
                                    interval = "1m",
                                    range = "1d",
                                    cacheBuster = now
                                )
                            } ?: return@withPermit null
                            val meta = result.meta ?: return@withPermit null
                            val validCloses = result.indicators?.quote?.firstOrNull()?.close
                                .orEmpty()
                                .filterNotNull()
                                .filter { it.isFinite() && it > 0.0 }
                            val price = meta.regularMarketPrice?.takeIf { it.isFinite() && it > 0.0 }
                                ?: validCloses.lastOrNull()
                                ?: return@withPermit null
                            val metaChange = meta.regularMarketChange?.takeIf { it.isFinite() }
                            val metaPct = meta.regularMarketChangePercent?.takeIf { it.isFinite() }
                            val prev = when {
                                metaChange != null && (price - metaChange) > 0.0 -> price - metaChange
                                meta.previousClose != null && meta.previousClose > 0.0 -> meta.previousClose
                                meta.chartPreviousClose != null && meta.chartPreviousClose > 0.0 -> meta.chartPreviousClose
                                else -> price
                            }
                            val change = metaChange ?: (price - prev)
                            val pct = metaPct ?: if (prev != 0.0) (change / prev) * 100.0 else 0.0
                            val quoteTime = meta.regularMarketTime?.takeIf { it > 0L }?.times(1000L) ?: now
                            val delayMins = (meta.exchangeDataDelayedBy ?: 0).coerceAtLeast(0)
                            spec.displayName to MarketIndex(
                                symbol = spec.yahooSymbol,
                                displayName = spec.displayName,
                                price = price,
                                previousClose = prev,
                                change = change,
                                changePercent = pct,
                                lastUpdatedMillis = quoteTime,
                                isDelayed = delayMins > 0,
                                delayMinutes = delayMins,
                                dataSource = "Yahoo Finance"
                            )
                        }
                    }
                }.awaitAll().filterNotNull().forEach { (name, idx) ->
                    resolved[name] = idx
                }
            }
        }
        resolved
    }

    /**
     * Fetches accurate real-time Indian index quotes (NIFTY 50, SENSEX, BANK NIFTY, INDIA VIX).
     * 1. Primary: TradingView Global Scanner (`global/scan`, which serves NSE:NIFTY, BSE:SENSEX,
     *    NSE:BANKNIFTY, NSE:INDIAVIX — unlike `india/scan` which only serves equity stocks).
     * 2. Secondary: Yahoo Finance `interval=1m, range=1d` (where `chartPreviousClose` is ALWAYS
     *    the exact official prior trading session close).
     * 3. Tertiary: Yahoo Finance `interval=1d, range=5d` using IST calendar-day matching against
     *    `regularMarketTime` to isolate the exact previous trading session's closing bar.
     */
    private suspend fun fetchRealTimeIndices(
        semaphore: Semaphore,
        now: Long
    ): List<IndexSnapshotEntity> = coroutineScope {
        val tvTickerToSpec = linkedMapOf(
            "NSE:NIFTY" to MarketUniverse.indices[0],
            "BSE:SENSEX" to MarketUniverse.indices[1],
            "NSE:BANKNIFTY" to MarketUniverse.indices[2],
            "NSE:INDIAVIX" to MarketUniverse.indices[3]
        )

        val tvDeferred = async {
            withTimeoutOrNull(3_500L) {
                runCatching {
                    val req = TradingViewScanRequest(
                        filter = emptyList(),
                        markets = listOf("global"),
                        symbols = TradingViewSymbols(tickers = tvTickerToSpec.keys.toList()),
                        columns = listOf("name", "close", "change", "change_abs", "update_mode"),
                        range = listOf(0, tvTickerToSpec.size)
                    )
                    val resp = globalScannerApi.scanGlobalSymbols(req)
                    val out = LinkedHashMap<String, IndexSnapshotEntity>()
                    for (row in resp.data.orEmpty()) {
                        val tvSym = row.s?.trim()?.uppercase() ?: continue
                        val spec = tvTickerToSpec[tvSym] ?: continue
                        val cols = row.d ?: continue
                        val close = cols.num(1)?.takeIf { it.isFinite() && it > 0.0 } ?: continue
                        val pctCol = cols.num(2)?.takeIf { it.isFinite() }
                        val absCol = cols.num(3)?.takeIf { it.isFinite() }
                        val updateMode = cols.str(4)?.trim()?.lowercase().orEmpty()
                        val (isDelayed, delayMins) = parseTradingViewDelay(updateMode)

                        val change = when {
                            absCol != null -> absCol
                            pctCol != null && pctCol > -99.9 -> close - (close / (1.0 + pctCol / 100.0))
                            else -> 0.0
                        }
                        val prevClose = (close - change).takeIf { it > 0.0 } ?: close
                        val pct = when {
                            pctCol != null -> pctCol
                            prevClose > 0.0 -> (change / prevClose) * 100.0
                            else -> 0.0
                        }
                        indexFeedMetaBySymbol[spec.symbol] = IndexFeedMeta(
                            isDelayed = isDelayed,
                            delayMinutes = delayMins,
                            dataSource = "TradingView"
                        )
                        out[spec.symbol] = IndexSnapshotEntity(
                            symbol = spec.symbol,
                            displayName = spec.displayName,
                            price = close,
                            previousClose = prevClose,
                            change = change,
                            changePercent = pct,
                            lastUpdatedMillis = now
                        )
                    }
                    out
                }.getOrNull()
            }.orEmpty()
        }

        val tvMap = tvDeferred.await()
        val missingSpecs = MarketUniverse.indices.filter { it.symbol !in tvMap }
        if (missingSpecs.isEmpty()) {
            return@coroutineScope MarketUniverse.indices.mapNotNull { tvMap[it.symbol] }
        }

        val yahooMap = missingSpecs.map { spec ->
            async {
                semaphore.withPermit {
                    // First try 1d intraday feed where Yahoo's chartPreviousClose is the exact
                    // official prior trading session's closing value.
                    val intradayResult = withTimeoutOrNull(3_000L) {
                        fetchChartWithFallback(
                            symbol = spec.symbol,
                            interval = "1m",
                            range = "1d",
                            cacheBuster = now
                        )
                    }
                    val parsedIntraday = intradayResult?.let { result ->
                        val meta = result.meta ?: return@let null
                        val validCloses = result.indicators?.quote?.firstOrNull()?.close
                            .orEmpty()
                            .filterNotNull()
                            .filter { it.isFinite() && it > 0.0 }
                        val price = meta.regularMarketPrice?.takeIf { it.isFinite() && it > 0.0 }
                            ?: validCloses.lastOrNull()
                            ?: return@let null
                        val metaChange = meta.regularMarketChange?.takeIf { it.isFinite() }
                        val metaPct = meta.regularMarketChangePercent?.takeIf { it.isFinite() }
                        val prev = when {
                            metaChange != null && (price - metaChange) > 0.0 -> price - metaChange
                            meta.previousClose != null && meta.previousClose > 0.0 -> meta.previousClose
                            meta.chartPreviousClose != null && meta.chartPreviousClose > 0.0 -> meta.chartPreviousClose
                            else -> null
                        } ?: return@let null
                        val change = metaChange ?: (price - prev)
                        val pct = metaPct ?: if (prev != 0.0) (change / prev) * 100.0 else 0.0
                        val quoteTime = meta.regularMarketTime?.takeIf { it > 0L }?.times(1000L) ?: now
                        val delayMins = (meta.exchangeDataDelayedBy ?: 0).coerceAtLeast(0)
                        indexFeedMetaBySymbol[spec.symbol] = IndexFeedMeta(
                            isDelayed = delayMins > 0,
                            delayMinutes = delayMins,
                            dataSource = "Yahoo Finance"
                        )
                        IndexSnapshotEntity(
                            symbol = spec.symbol,
                            displayName = spec.displayName,
                            price = price,
                            previousClose = prev,
                            change = change,
                            changePercent = pct,
                            lastUpdatedMillis = quoteTime
                        )
                    }
                    if (parsedIntraday != null) {
                        return@withPermit spec.symbol to parsedIntraday
                    }

                    // Fallback to 5d daily feed using IST calendar day matching so we always pick
                    // the true previous trading session's close (never 5-day-old chartPreviousClose).
                    withTimeoutOrNull(3_500L) {
                        fetchChartWithFallback(
                            symbol = spec.symbol,
                            interval = "1d",
                            range = "5d",
                            cacheBuster = now + 1L
                        )
                    }?.let { result ->
                        val meta = result.meta ?: return@let null
                        val timestamps = result.timestamp.orEmpty()
                        val rawCloses = result.indicators?.quote?.firstOrNull()?.close.orEmpty()
                        val validPairs = timestamps.indices.mapNotNull { i ->
                            val c = rawCloses.getOrNull(i)?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
                            timestamps[i] to c
                        }
                        val price = meta.regularMarketPrice?.takeIf { it.isFinite() && it > 0.0 }
                            ?: validPairs.lastOrNull()?.second
                            ?: return@let null

                        val metaChange = meta.regularMarketChange?.takeIf { it.isFinite() }
                        val metaPct = meta.regularMarketChangePercent?.takeIf { it.isFinite() }
                        val refSec = meta.regularMarketTime?.takeIf { it > 0L } ?: (now / 1000L)
                        val refIstDay = (refSec + 19800L) / 86400L

                        val prevFromDailyBars = when {
                            validPairs.size >= 2 -> {
                                val lastBarIstDay = (validPairs.last().first + 19800L) / 86400L
                                if (lastBarIstDay >= refIstDay) {
                                    validPairs[validPairs.lastIndex - 1].second
                                } else {
                                    validPairs.last().second
                                }
                            }
                            else -> null
                        }

                        val prev = when {
                            metaChange != null && (price - metaChange) > 0.0 -> price - metaChange
                            meta.previousClose != null && meta.previousClose > 0.0 -> meta.previousClose
                            prevFromDailyBars != null && prevFromDailyBars > 0.0 -> prevFromDailyBars
                            meta.chartPreviousClose != null && meta.chartPreviousClose > 0.0 -> meta.chartPreviousClose
                            else -> price
                        }
                        val change = metaChange ?: (price - prev)
                        val pct = metaPct ?: if (prev != 0.0) (change / prev) * 100.0 else 0.0
                        val quoteTime = meta.regularMarketTime?.takeIf { it > 0L }?.times(1000L) ?: now
                        val delayMins = (meta.exchangeDataDelayedBy ?: 0).coerceAtLeast(0)
                        indexFeedMetaBySymbol[spec.symbol] = IndexFeedMeta(
                            isDelayed = delayMins > 0,
                            delayMinutes = delayMins,
                            dataSource = "Yahoo Finance"
                        )
                        spec.symbol to IndexSnapshotEntity(
                            symbol = spec.symbol,
                            displayName = spec.displayName,
                            price = price,
                            previousClose = prev,
                            change = change,
                            changePercent = pct,
                            lastUpdatedMillis = quoteTime
                        )
                    }
                }
            }
        }.awaitAll().filterNotNull().toMap()

        MarketUniverse.indices.mapNotNull { spec ->
            tvMap[spec.symbol] ?: yahooMap[spec.symbol]
        }
    }

    private fun parseTradingViewDelay(updateMode: String): Pair<Boolean, Int> {
        if (updateMode.isBlank() || updateMode == "streaming") return false to 0
        if (updateMode.startsWith("delayed")) {
            val seconds = updateMode.substringAfterLast('_', "").toIntOrNull()
            val mins = if (seconds != null && seconds > 0) (seconds / 60).coerceAtLeast(1) else 15
            return true to mins
        }
        return false to 0
    }

    private suspend fun upsertDifferential(
        existingBySymbol: Map<String, StockSnapshotEntity>,
        updatedList: List<StockSnapshotEntity>
    ) {
        val toWrite = updatedList.filter { fresh ->
            val old = existingBySymbol[fresh.symbol] ?: return@filter true
            hasMeaningfulMarketChange(old, fresh)
        }
        if (toWrite.isNotEmpty()) {
            toWrite.chunked(500).forEach { batch ->
                dao.upsertStocks(batch)
            }
        }
    }

    private fun hasMeaningfulMarketChange(
        old: StockSnapshotEntity,
        fresh: StockSnapshotEntity
    ): Boolean {
        if (old.lastPrice != fresh.lastPrice ||
            old.previousClose != fresh.previousClose ||
            old.openPrice != fresh.openPrice ||
            old.dayHigh != fresh.dayHigh ||
            old.dayLow != fresh.dayLow ||
            old.week52High != fresh.week52High ||
            old.week52Low != fresh.week52Low ||
            old.volume != fresh.volume ||
            old.weekAvgVolume != fresh.weekAvgVolume ||
            old.activeTimeframeName != fresh.activeTimeframeName ||
            old.rsi14 != fresh.rsi14 ||
            old.macdLine != fresh.macdLine ||
            old.macdSignal != fresh.macdSignal ||
            old.vwap != fresh.vwap ||
            old.ema20 != fresh.ema20 ||
            old.ema50 != fresh.ema50 ||
            old.recAllDaily != fresh.recAllDaily ||
            old.recAll1m != fresh.recAll1m ||
            old.recAll5m != fresh.recAll5m ||
            old.recAll15m != fresh.recAll15m ||
            old.recAll30m != fresh.recAll30m ||
            old.recAll1h != fresh.recAll1h ||
            old.recAll1w != fresh.recAll1w ||
            old.maBitsD1 != fresh.maBitsD1 ||
            old.maBits5m != fresh.maBits5m ||
            old.maBits15m != fresh.maBits15m ||
            old.maBits30m != fresh.maBits30m ||
            old.maBits1h != fresh.maBits1h ||
            old.maBitsW1 != fresh.maBitsW1 ||
            old.peRatio != fresh.peRatio ||
            old.roePct != fresh.roePct ||
            old.ttmGrowthPct != fresh.ttmGrowthPct ||
            old.operatingMarginPct != fresh.operatingMarginPct ||
            old.netMarginPct != fresh.netMarginPct ||
            old.ebitdaMarginPct != fresh.ebitdaMarginPct ||
            old.candlesJson != fresh.candlesJson ||
            old.intradayCandlesJson != fresh.intradayCandlesJson ||
            old.dailyCandlesJson != fresh.dailyCandlesJson
        ) {
            return true
        }
        return (fresh.lastUpdatedMillis - old.lastUpdatedMillis) >= 60_000L
    }

    private fun defaultUniverseFilters(): List<TradingViewFilter> = listOf(
        TradingViewFilter(left = "type", operation = "in_range", right = listOf("stock")),
        TradingViewFilter(left = "exchange", operation = "in_range", right = listOf("NSE", "BSE")),
        TradingViewFilter(left = "close", operation = "greater", right = 0),
        TradingViewFilter(left = "market_cap_basic", operation = "greater", right = DEFAULT_SCAN_MIN_MARKET_CAP_INR),
        TradingViewFilter(left = "market_cap_basic", operation = "less", right = DEFAULT_SCAN_MAX_MARKET_CAP_INR)
    )

    internal suspend fun scanAllNseBseStocks(
        timeframe: ChartTimeframe,
        nowMillis: Long,
        onFirstPageReady: (suspend (List<StockSnapshotEntity>) -> Unit)? = null
    ): List<StockSnapshotEntity> {
        val firstPageSize = if (onFirstPageReady != null) COLD_FIRST_PAGE_SIZE else WARM_FIRST_PAGE_SIZE
        val pageSize = FULL_SCAN_CHUNK_SIZE
        val maxRowsToScan = 15000
        val filters = defaultUniverseFilters()

        var activeColumns = ScannerColumns.all
        val firstRequest = TradingViewScanRequest(
            filter = filters,
            columns = activeColumns,
            range = listOf(0, firstPageSize)
        )
        var firstResponse = runCatching { scannerApi.scanIndiaStocks(firstRequest) }.getOrNull()
        if (firstResponse == null) {
            activeColumns = ScannerColumns.coreWithBaseExtended
            val baseExtRequest = TradingViewScanRequest(
                filter = filters,
                columns = activeColumns,
                range = listOf(0, firstPageSize)
            )
            firstResponse = runCatching { scannerApi.scanIndiaStocks(baseExtRequest) }.getOrNull()
        }
        if (firstResponse == null) {
            activeColumns = ScannerColumns.coreAll
            val coreRequest = TradingViewScanRequest(
                filter = filters,
                columns = activeColumns,
                range = listOf(0, firstPageSize)
            )
            firstResponse = runCatching { scannerApi.scanIndiaStocks(coreRequest) }.getOrNull()
        }
        if (firstResponse == null) return emptyList()

        val firstRows = firstResponse.data.orEmpty()
        if (firstRows.isEmpty()) return emptyList()

        val totalAvailable = (firstResponse.totalCount ?: firstRows.size).coerceAtMost(maxRowsToScan)
        val firstEntities = firstRows.mapNotNull { it.toStockSnapshotEntity(timeframe, nowMillis) }

        if (totalAvailable <= firstPageSize || firstRows.size < firstPageSize) {
            return ExchangeDeduplicator.deduplicateEntities(firstEntities)
        }

        if (onFirstPageReady != null && firstEntities.isNotEmpty()) {
            runCatching { onFirstPageReady(ExchangeDeduplicator.deduplicateEntities(firstEntities)) }
        }

        val remainingOffsets = mutableListOf<Int>()
        var nextOffset = firstRows.size
        while (nextOffset < totalAvailable) {
            remainingOffsets.add(nextOffset)
            nextOffset += pageSize
        }

        val remainingEntities = coroutineScope {
            remainingOffsets.map { offset ->
                async {
                    val req = TradingViewScanRequest(
                        filter = filters,
                        columns = activeColumns,
                        range = listOf(offset, (offset + pageSize).coerceAtMost(maxRowsToScan))
                    )
                    val resp = runCatching { scannerApi.scanIndiaStocks(req) }.getOrNull()
                    resp?.data.orEmpty().mapNotNull { it.toStockSnapshotEntity(timeframe, nowMillis) }
                }
            }.awaitAll().flatten()
        }

        return ExchangeDeduplicator.deduplicateEntities(firstEntities + remainingEntities)
    }

    private suspend fun scanPriorityLiveQuoteUpdates(
        timeframe: ChartTimeframe,
        existingBySymbol: Map<String, StockSnapshotEntity>,
        prioritySymbols: Set<String>,
        nowMillis: Long
    ): List<StockSnapshotEntity> = coroutineScope {
        val filters = defaultUniverseFilters()
        val topLiquidDeferred = async {
            runCatching {
                scannerApi.scanIndiaStocks(
                    TradingViewScanRequest(
                        filter = filters,
                        columns = ScannerColumns.LiveFast.columns,
                        range = listOf(0, PRIORITY_TOP_LIMIT)
                    )
                )
            }.getOrNull()?.data.orEmpty()
        }

        val targetTickers = prioritySymbols.asSequence()
            .mapNotNull { sym ->
                val clean = sym.trim().uppercase()
                when {
                    clean.endsWith(".NS") -> "NSE:${clean.removeSuffix(".NS")}"
                    clean.endsWith(".BO") -> "BSE:${clean.removeSuffix(".BO")}"
                    clean.isNotEmpty() -> "NSE:$clean"
                    else -> null
                }
            }
            .distinct()
            .take(150)
            .toList()

        val targetedDeferred = if (targetTickers.isNotEmpty()) {
            async {
                runCatching {
                    scannerApi.scanIndiaStocks(
                        TradingViewScanRequest(
                            filter = emptyList(),
                            symbols = TradingViewSymbols(tickers = targetTickers),
                            columns = ScannerColumns.LiveFast.columns,
                            range = listOf(0, targetTickers.size)
                        )
                    )
                }.getOrNull()?.data.orEmpty()
            }
        } else null

        val combinedRows = topLiquidDeferred.await() + targetedDeferred?.await().orEmpty()
        if (combinedRows.isEmpty()) return@coroutineScope emptyList()
        val updatedEntities = combinedRows.mapNotNull { row ->
            mergeFastLiveRow(row, existingBySymbol, timeframe, nowMillis)
        }
        ExchangeDeduplicator.deduplicateEntities(updatedEntities)
    }

    private suspend fun scanFastLiveQuoteUpdates(
        timeframe: ChartTimeframe,
        existingBySymbol: Map<String, StockSnapshotEntity>,
        nowMillis: Long
    ): List<StockSnapshotEntity> {
        val pageSize = 3500
        val maxRowsToScan = 15000
        val filters = defaultUniverseFilters()
        val firstResponse = runCatching {
            scannerApi.scanIndiaStocks(
                TradingViewScanRequest(
                    filter = filters,
                    columns = ScannerColumns.LiveFast.columns,
                    range = listOf(0, pageSize)
                )
            )
        }.getOrNull() ?: return emptyList()

        val firstRows = firstResponse.data.orEmpty()
        if (firstRows.isEmpty()) return emptyList()

        val totalAvailable = (firstResponse.totalCount ?: firstRows.size).coerceAtMost(maxRowsToScan)
        val remainingOffsets = mutableListOf<Int>()
        var nextOffset = firstRows.size
        while (firstRows.size >= pageSize && nextOffset < totalAvailable) {
            remainingOffsets.add(nextOffset)
            nextOffset += pageSize
        }

        val remainingRows = if (remainingOffsets.isEmpty()) {
            emptyList()
        } else {
            coroutineScope {
                remainingOffsets.map { offset ->
                    async {
                        runCatching {
                            scannerApi.scanIndiaStocks(
                                TradingViewScanRequest(
                                    filter = filters,
                                    columns = ScannerColumns.LiveFast.columns,
                                    range = listOf(offset, (offset + pageSize).coerceAtMost(maxRowsToScan))
                                )
                            )
                        }.getOrNull()?.data.orEmpty()
                    }
                }.awaitAll().flatten()
            }
        }

        val updatedEntities = (firstRows + remainingRows).mapNotNull { row ->
            mergeFastLiveRow(row, existingBySymbol, timeframe, nowMillis)
        }
        return ExchangeDeduplicator.deduplicateEntities(updatedEntities)
    }

    private fun mergeFastLiveRow(
        row: TradingViewScanRow,
        existingBySymbol: Map<String, StockSnapshotEntity>,
        timeframe: ChartTimeframe,
        nowMillis: Long
    ): StockSnapshotEntity? {
        val cols = row.d ?: return null
        val rawExchange = (cols.str(ScannerColumns.LiveFast.EXCHANGE)
            ?: row.s?.substringBefore(':', missingDelimiterValue = ""))
            ?.trim()?.uppercase()
            ?: return null
        if (rawExchange != "NSE" && rawExchange != "BSE") return null

        val ticker = (cols.str(ScannerColumns.LiveFast.NAME)
            ?: row.s?.substringAfter(':', missingDelimiterValue = ""))
            ?.trim()?.uppercase()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        val symbolSuffix = if (rawExchange == "BSE") "BO" else "NS"
        val symbol = "$ticker.$symbolSuffix"
        val existing = existingBySymbol[symbol] ?: return null

        val lastPrice = cols.num(ScannerColumns.LiveFast.CLOSE)?.takeIf { it > 0.0 } ?: return null
        val changePct = cols.num(ScannerColumns.LiveFast.CHANGE_PCT) ?: 0.0
        val prevClose = if (changePct > -99.9) {
            (lastPrice / (1.0 + (changePct / 100.0))).coerceAtLeast(0.01)
        } else {
            existing.previousClose
        }
        val openPrice = cols.num(ScannerColumns.LiveFast.OPEN)?.takeIf { it > 0.0 } ?: existing.openPrice
        val dayHigh = cols.num(ScannerColumns.LiveFast.HIGH)?.takeIf { it > 0.0 } ?: max(lastPrice, existing.dayHigh)
        val dayLow = cols.num(ScannerColumns.LiveFast.LOW)?.takeIf { it > 0.0 } ?: min(lastPrice, existing.dayLow)
        val volume = cols.num(ScannerColumns.LiveFast.VOLUME)?.toLong()?.coerceAtLeast(0L) ?: existing.volume
        val relVol10d = cols.num(ScannerColumns.LiveFast.REL_VOL_10D)?.takeIf { it > 0.0 }
        val weekAvgVol = when {
            relVol10d != null && relVol10d > 0.02 && volume > 0L ->
                (volume.toDouble() / relVol10d).roundToLong().coerceAtLeast(1L)
            else -> existing.weekAvgVolume
        }

        return existing.copy(
            lastPrice = lastPrice,
            previousClose = prevClose,
            openPrice = openPrice,
            dayHigh = dayHigh,
            dayLow = dayLow,
            week52High = max(existing.week52High, max(dayHigh, lastPrice)),
            week52Low = min(existing.week52Low, min(dayLow, lastPrice)).coerceAtLeast(0.01),
            volume = volume,
            weekAvgVolume = weekAvgVol,
            lastUpdatedMillis = nowMillis,
            rsi14 = cols.num(ScannerColumns.LiveFast.RSI) ?: existing.rsi14,
            macdLine = cols.num(ScannerColumns.LiveFast.MACD_LINE) ?: existing.macdLine,
            macdSignal = cols.num(ScannerColumns.LiveFast.MACD_SIGNAL) ?: existing.macdSignal,
            vwap = cols.num(ScannerColumns.LiveFast.VWAP) ?: ((dayHigh + dayLow + lastPrice) / 3.0),
            ema20 = cols.num(ScannerColumns.LiveFast.EMA20) ?: existing.ema20,
            ema50 = cols.num(ScannerColumns.LiveFast.EMA50) ?: existing.ema50,
            recAllDaily = cols.num(ScannerColumns.LiveFast.REC_ALL_DAILY) ?: existing.recAllDaily,
            recAll1m = cols.num(ScannerColumns.LiveFast.REC_ALL_1M) ?: existing.recAll1m,
            recAll5m = cols.num(ScannerColumns.LiveFast.REC_ALL_5M) ?: existing.recAll5m,
            recAll15m = cols.num(ScannerColumns.LiveFast.REC_ALL_15M) ?: existing.recAll15m,
            recAll30m = cols.num(ScannerColumns.LiveFast.REC_ALL_30M) ?: existing.recAll30m,
            recAll1h = cols.num(ScannerColumns.LiveFast.REC_ALL_1H) ?: existing.recAll1h,
            recAll1w = cols.num(ScannerColumns.LiveFast.REC_ALL_1W) ?: existing.recAll1w,
            activeTimeframeName = timeframe.name,
            perf1wPct = cols.num(ScannerColumns.LiveFast.PERF_1W) ?: existing.perf1wPct,
            perf1mPct = cols.num(ScannerColumns.LiveFast.PERF_1M) ?: existing.perf1mPct,
            perf3mPct = cols.num(ScannerColumns.LiveFast.PERF_3M) ?: existing.perf3mPct,
            perf6mPct = cols.num(ScannerColumns.LiveFast.PERF_6M) ?: existing.perf6mPct,
            perf1yPct = cols.num(ScannerColumns.LiveFast.PERF_1Y) ?: existing.perf1yPct,
            perf5yPct = cols.num(ScannerColumns.LiveFast.PERF_5Y) ?: existing.perf5yPct
        )
    }

    internal fun parseScannerRows(
        rows: List<TradingViewScanRow>,
        timeframe: ChartTimeframe,
        nowMillis: Long
    ): List<StockSnapshotEntity> {
        val rawEntities = rows.mapNotNull { it.toStockSnapshotEntity(timeframe, nowMillis) }
        return ExchangeDeduplicator.deduplicateEntities(rawEntities)
    }

    private fun TradingViewScanRow.toStockSnapshotEntity(
        timeframe: ChartTimeframe,
        nowMillis: Long
    ): StockSnapshotEntity? {
        val cols = d ?: return null
        val rawExchange = (cols.str(ScannerColumns.EXCHANGE)
            ?: s?.substringBefore(':', missingDelimiterValue = ""))
            ?.trim()?.uppercase()
            ?: return null
        if (rawExchange != "NSE" && rawExchange != "BSE") return null

        val ticker = (cols.str(ScannerColumns.NAME)
            ?: s?.substringAfter(':', missingDelimiterValue = ""))
            ?.trim()?.uppercase()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        val lastPrice = cols.num(ScannerColumns.CLOSE)?.takeIf { it > 0.0 } ?: return null
        val changePct = cols.num(ScannerColumns.CHANGE_PCT) ?: 0.0
        val prevClose = if (changePct > -99.9) {
            (lastPrice / (1.0 + (changePct / 100.0))).coerceAtLeast(0.01)
        } else {
            lastPrice
        }

        val openPrice = cols.num(ScannerColumns.OPEN)?.takeIf { it > 0.0 } ?: prevClose
        val dayHigh = cols.num(ScannerColumns.HIGH)?.takeIf { it > 0.0 } ?: max(openPrice, lastPrice)
        val dayLow = cols.num(ScannerColumns.LOW)?.takeIf { it > 0.0 } ?: min(openPrice, lastPrice)
        val w52High = max(cols.num(ScannerColumns.PRICE_52W_HIGH) ?: dayHigh, max(dayHigh, lastPrice))
        val w52Low = min(
            cols.num(ScannerColumns.PRICE_52W_LOW)?.takeIf { it > 0.0 } ?: dayLow,
            min(dayLow, lastPrice)
        ).coerceAtLeast(0.01)

        val volume = cols.num(ScannerColumns.VOLUME)?.toLong()?.coerceAtLeast(0L) ?: 0L
        val avgVol10d = cols.num(ScannerColumns.AVG_VOL_10D)?.toLong()?.coerceAtLeast(0L) ?: 0L
        val avgVol30d = cols.num(ScannerColumns.AVG_VOL_30D)?.toLong()?.coerceAtLeast(0L) ?: 0L
        val vol1W = cols.num(ScannerColumns.VOL_1W)?.toLong()?.coerceAtLeast(0L) ?: 0L
        val relVol10d = cols.num(ScannerColumns.REL_VOL_10D)?.takeIf { it > 0.0 }

        val dailyWeekAvgVol = when {
            vol1W > 0L -> (vol1W / 5L).coerceAtLeast(1L)
            avgVol10d > 0L -> avgVol10d
            avgVol30d > 0L -> avgVol30d
            else -> volume.coerceAtLeast(1L)
        }
        val fifteenDayAvgVol = when {
            avgVol10d > 0L && avgVol30d > 0L -> ((avgVol10d * 2L + avgVol30d) / 3L).coerceAtLeast(1L)
            avgVol10d > 0L -> avgVol10d
            avgVol30d > 0L -> avgVol30d
            else -> dailyWeekAvgVol
        }
        val oneMonthAvgVol = avgVol30d.takeIf { it > 0L } ?: fifteenDayAvgVol
        val oneDayAgoVol = avgVol10d.takeIf { it > 0L } ?: dailyWeekAvgVol

        // Time-of-day normalized volume baseline using relative_volume_10d_calc when live volume > 0
        val weekAvgVol = when {
            relVol10d != null && relVol10d > 0.02 && volume > 0L ->
                (volume.toDouble() / relVol10d).roundToLong().coerceAtLeast(1L)
            else -> dailyWeekAvgVol
        }

        val symbolSuffix = if (rawExchange == "BSE") "BO" else "NS"
        val symbol = "$ticker.$symbolSuffix"
        val curatedMeta = MarketUniverse.findMetadata(symbol)
            ?: MarketUniverse.findMetadata("$ticker.NS")

        val marketCapBasic = cols.num(ScannerColumns.MARKET_CAP_BASIC)
        val marketCapCr = marketCapBasic
            ?.takeIf { it > 0.0 }
            ?.let { (it / 10_000_000.0).roundToLong().coerceAtLeast(0L) }
            ?: curatedMeta?.marketCapCr
            ?: 0L

        val companyName = cols.str(ScannerColumns.DESCRIPTION)?.trim()?.takeIf { it.isNotEmpty() }
            ?: curatedMeta?.companyName
            ?: ticker
        val sector = curatedMeta?.sector ?: normalizeSector(cols.str(ScannerColumns.SECTOR))

        val peRatio = cols.num(ScannerColumns.PE_TTM)?.takeIf { it > 0.0 && it < 1000.0 }
            ?: curatedMeta?.fundamentals?.peRatio
            ?: 22.0
        val roePct = cols.num(ScannerColumns.ROE)
            ?: curatedMeta?.fundamentals?.roePct
            ?: 14.0
        val revYoyTtm = cols.num(ScannerColumns.REV_YOY_TTM)
        val epsYoyTtm = cols.num(ScannerColumns.EPS_YOY_TTM)
        val epsYoyFq = cols.num(ScannerColumns.EPS_YOY_FQ)
        val epsQoqFq = cols.num(ScannerColumns.EPS_QOQ_FQ)

        val salesQoqFq = cols.num(ScannerColumns.SALES_QOQ_FQ)
        val salesYoyFq = cols.num(ScannerColumns.SALES_YOY_FQ)
        val salesYoyFy = cols.num(ScannerColumns.SALES_YOY_FY)
        val profitQoqFq = cols.num(ScannerColumns.PROFIT_QOQ_FQ)
        val profitYoyFq = cols.num(ScannerColumns.PROFIT_YOY_FQ)
        val profitYoyTtm = cols.num(ScannerColumns.PROFIT_YOY_TTM)
        val profitYoyFy = cols.num(ScannerColumns.PROFIT_YOY_FY)
        val epsYoyFy = cols.num(ScannerColumns.EPS_YOY_FY)
        val ebitdaQoqFq = cols.num(ScannerColumns.EBITDA_QOQ_FQ)
        val ebitdaYoyFq = cols.num(ScannerColumns.EBITDA_YOY_FQ)
        val ebitdaYoyTtm = cols.num(ScannerColumns.EBITDA_YOY_TTM)
        val ebitdaYoyFy = cols.num(ScannerColumns.EBITDA_YOY_FY)

        val roicPct = cols.num(ScannerColumns.ROIC)
        val debtToEquity = cols.num(ScannerColumns.DEBT_TO_EQUITY)
        val operatingMarginPct = cols.num(ScannerColumns.OPERATING_MARGIN_TTM)
        val netMarginPct = cols.num(ScannerColumns.NET_MARGIN_TTM)
        val ebitdaRaw = cols.num(ScannerColumns.EBITDA)
        val totalRevenue = cols.num(ScannerColumns.TOTAL_REVENUE)
        val ebitdaMarginPct = com.example.domain.indicator.FinancialAnalysisCalculator.computeEbitdaMarginPct(
            ebitda = ebitdaRaw,
            revenue = totalRevenue
        )

        fun meanOf(vararg vals: Double?): Double? =
            vals.filterNotNull().takeIf { it.isNotEmpty() }?.average()

        val ttmGrowthPct = meanOf(revYoyTtm, profitYoyTtm, epsYoyTtm, ebitdaYoyTtm)
            ?: curatedMeta?.fundamentals?.ttmGrowthPct
            ?: 8.0
        val yoyGrowthPct = meanOf(salesYoyFy, profitYoyFy, epsYoyFy, ebitdaYoyFy)
            ?: revYoyTtm
            ?: epsYoyTtm
            ?: curatedMeta?.fundamentals?.yoyGrowthPct
            ?: 8.0
        val qoqYoyGrowthPct = meanOf(salesYoyFq, profitYoyFq, epsYoyFq, ebitdaYoyFq)
            ?: curatedMeta?.fundamentals?.qoqYoyGrowthPct
            ?: ttmGrowthPct
        val qoqGrowthPct = meanOf(salesQoqFq, profitQoqFq, epsQoqFq, ebitdaQoqFq)
            ?: curatedMeta?.fundamentals?.qoqGrowthPct
            ?: (qoqYoyGrowthPct * 0.4)

        return StockSnapshotEntity(
            symbol = symbol,
            lastPrice = lastPrice,
            previousClose = prevClose,
            openPrice = openPrice,
            dayHigh = dayHigh,
            dayLow = dayLow,
            week52High = w52High,
            week52Low = w52Low,
            volume = volume,
            weekAvgVolume = weekAvgVol,
            candlesJson = "[]",
            lastUpdatedMillis = nowMillis,
            intradayCandlesJson = "[]",
            dailyCandlesJson = "[]",
            dailySyncedMillis = 0L,
            ticker = ticker,
            companyName = companyName,
            exchange = rawExchange,
            sector = sector,
            marketCapCr = marketCapCr,
            oneDayAgoVolume = oneDayAgoVol,
            dailyWeekAvgVolume = dailyWeekAvgVol,
            fifteenDayAvgVolume = fifteenDayAvgVol,
            oneMonthAvgVolume = oneMonthAvgVol,
            rsi14 = cols.num(ScannerColumns.RSI) ?: 50.0,
            macdLine = cols.num(ScannerColumns.MACD_LINE) ?: 0.0,
            macdSignal = cols.num(ScannerColumns.MACD_SIGNAL) ?: 0.0,
            vwap = cols.num(ScannerColumns.VWAP) ?: ((dayHigh + dayLow + lastPrice) / 3.0),
            ema20 = cols.num(ScannerColumns.EMA20) ?: lastPrice,
            ema50 = cols.num(ScannerColumns.EMA50) ?: lastPrice,
            peRatio = peRatio,
            roePct = roePct,
            qoqGrowthPct = qoqGrowthPct,
            qoqYoyGrowthPct = qoqYoyGrowthPct,
            ttmGrowthPct = ttmGrowthPct,
            yoyGrowthPct = yoyGrowthPct,
            recAllDaily = cols.num(ScannerColumns.REC_ALL_DAILY),
            recAll1m = cols.num(ScannerColumns.REC_ALL_1M),
            recAll5m = cols.num(ScannerColumns.REC_ALL_5M),
            recAll15m = cols.num(ScannerColumns.REC_ALL_15M),
            recAll30m = cols.num(ScannerColumns.REC_ALL_30M),
            recAll1h = cols.num(ScannerColumns.REC_ALL_1H),
            recAll1w = cols.num(ScannerColumns.REC_ALL_1W),
            activeTimeframeName = timeframe.name,
            maBitsD1 = encodeScannerMaBitmask(cols, tfOrderIndex = 0, close = lastPrice),
            maBits5m = encodeScannerMaBitmask(cols, tfOrderIndex = 1, close = lastPrice),
            maBits15m = encodeScannerMaBitmask(cols, tfOrderIndex = 2, close = lastPrice),
            maBits30m = encodeScannerMaBitmask(cols, tfOrderIndex = 3, close = lastPrice),
            maBits1h = encodeScannerMaBitmask(cols, tfOrderIndex = 4, close = lastPrice),
            maBitsW1 = encodeScannerMaBitmask(cols, tfOrderIndex = 5, close = lastPrice),
            salesQoqGrowthPct = salesQoqFq,
            salesQoqYoyGrowthPct = salesYoyFq,
            salesTtmGrowthPct = revYoyTtm,
            salesYoyGrowthPct = salesYoyFy,
            profitQoqGrowthPct = profitQoqFq,
            profitQoqYoyGrowthPct = profitYoyFq,
            profitTtmGrowthPct = profitYoyTtm,
            profitYoyGrowthPct = profitYoyFy,
            epsQoqGrowthPct = epsQoqFq,
            epsQoqYoyGrowthPct = epsYoyFq,
            epsTtmGrowthPct = epsYoyTtm,
            epsYoyGrowthPct = epsYoyFy,
            ebitdaQoqGrowthPct = ebitdaQoqFq,
            ebitdaQoqYoyGrowthPct = ebitdaYoyFq,
            ebitdaTtmGrowthPct = ebitdaYoyTtm,
            ebitdaYoyGrowthPct = ebitdaYoyFy,
            roicPct = roicPct,
            debtToEquity = debtToEquity,
            operatingMarginPct = operatingMarginPct,
            netMarginPct = netMarginPct,
            ebitdaMarginPct = ebitdaMarginPct,
            perf1wPct = cols.num(ScannerColumns.PERF_1W),
            perf1mPct = cols.num(ScannerColumns.PERF_1M),
            perf3mPct = cols.num(ScannerColumns.PERF_3M),
            perf6mPct = cols.num(ScannerColumns.PERF_6M),
            perf1yPct = cols.num(ScannerColumns.PERF_1Y),
            perf5yPct = cols.num(ScannerColumns.PERF_5Y)
        )
    }

    private fun encodeScannerMaBitmask(
        cols: List<Any?>,
        tfOrderIndex: Int,
        close: Double
    ): Long {
        val start = ScannerColumns.maBlockStart(tfOrderIndex)
        val count = ScannerColumns.maPeriods.size
        val emas = List(count) { i -> cols.num(start + i) }
        val smas = List(count) { i -> cols.num(start + count + i) }
        return MovingAverageBitmask.encode(close = close, emas = emas, smas = smas)
    }

    private suspend fun refreshViaYahooFallback(
        timeframe: ChartTimeframe,
        semaphore: Semaphore,
        now: Long
    ): Int {
        val existingMap = dao.getAllStocksOnce().associateBy { it.symbol }
        val dailyRefreshThresholdMillis = 5L * 60L * 1000L
        var totalLoaded = 0
        val accumulatedEntities = mutableListOf<StockSnapshotEntity>()

        for (batch in MarketUniverse.stocks.chunked(24)) {
            val batchEntities = coroutineScope {
                batch.map { spec ->
                    async {
                        semaphore.withPermit {
                            val reqNow = System.currentTimeMillis()
                            val existing = existingMap[spec.symbol]
                            val needsDailyFetch = existing == null ||
                                existing.dailyCandlesJson == "[]" ||
                                (reqNow - existing.dailySyncedMillis) > dailyRefreshThresholdMillis
                            val needsIntradayFetch = timeframe != ChartTimeframe.M5 &&
                                (existing == null || existing.intradayCandlesJson == "[]")

                            val mainDeferred = async {
                                fetchChartWithFallback(
                                    symbol = spec.symbol,
                                    interval = timeframe.interval,
                                    range = timeframe.range,
                                    cacheBuster = reqNow
                                )
                            }
                            val dailyDeferred = if (needsDailyFetch && timeframe != ChartTimeframe.D1) {
                                async {
                                    fetchChartWithFallback(
                                        symbol = spec.symbol,
                                        interval = ChartTimeframe.D1.interval,
                                        range = "3mo",
                                        cacheBuster = reqNow + 2L
                                    )
                                }
                            } else null
                            val intradayDeferred = if (needsIntradayFetch) {
                                async {
                                    fetchChartWithFallback(
                                        symbol = spec.symbol,
                                        interval = ChartTimeframe.M5.interval,
                                        range = ChartTimeframe.M5.range,
                                        cacheBuster = reqNow + 3L
                                    )
                                }
                            } else null

                            val result = mainDeferred.await() ?: return@withPermit null
                            val dailyResult = dailyDeferred?.await()
                            val intradayResult = intradayDeferred?.await()
                            parseStockEntityForTimeframe(
                                metaSpec = spec,
                                result = result,
                                timeframe = timeframe,
                                nowMillis = now,
                                existing = existing,
                                dailyResult = dailyResult,
                                intraday5mResult = intradayResult
                            )
                        }
                    }
                }.awaitAll().filterNotNull().distinctBy { it.symbol }
            }
            if (batchEntities.isNotEmpty()) {
                accumulatedEntities.addAll(batchEntities)
                totalLoaded += batchEntities.size
            }
        }

        if (accumulatedEntities.isNotEmpty()) {
            dao.upsertStocks(accumulatedEntities.distinctBy { it.symbol })
        }
        return totalLoaded
    }

    /**
     * Hydrates genuine OHLC candles from Yahoo Finance for stocks being screened with
     * multi-timeframe Price Indicators (5m/15m/30m/1h from 5m 1mo; Daily/Weekly/Monthly from 1d 5y).
     * Upserts batches into Room so ScreenerScreen updates live without fabricating any dummy candles.
     */
    suspend fun hydratePriceIndicatorCandles(
        symbols: List<String>,
        needsIntraday: Boolean,
        needsDailyOrHigher: Boolean
    ) = withContext(Dispatchers.IO) {
        if (symbols.isEmpty() || (!needsIntraday && !needsDailyOrHigher)) return@withContext
        val nowMillis = System.currentTimeMillis()
        val intradayStaleMillis = 5L * 60L * 1000L
        val dailyStaleMillis = 15L * 60L * 1000L
        val existingBySymbol = try {
            dao.getAllStocksOnce().associateBy { it.symbol }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w("MarketRepository", "Unable to read stocks for OHLC hydration: ${t.message}")
            return@withContext
        }

        val workList = symbols.distinct().take(72).mapNotNull { sym ->
            val entity = existingBySymbol[sym] ?: return@mapNotNull null
            val need5m = needsIntraday && (
                entity.intradayCandlesJson.length <= 4 ||
                    (nowMillis - entity.dailySyncedMillis) > intradayStaleMillis
                )
            val need1d = needsDailyOrHigher && (
                entity.dailyCandlesJson.length <= 4 ||
                    (nowMillis - entity.dailySyncedMillis) > dailyStaleMillis ||
                    !hasAtLeastCandles(entity.dailyCandlesJson, 250)
                )
            if (!need5m && !need1d) null else Triple(entity, need5m, need1d)
        }
        if (workList.isEmpty()) return@withContext

        val semaphore = Semaphore(10)
        // Hydrate a fast first wave of 12 stocks so matching symbols appear in UI immediately,
        // then process remaining candidates in larger parallel waves of 24.
        val waves = buildList {
            if (workList.size <= 12) {
                add(workList)
            } else {
                add(workList.subList(0, 12))
                addAll(workList.subList(12, workList.size).chunked(24))
            }
        }
        for (chunk in waves) {
            val updatedBatch = try {
                coroutineScope {
                    chunk.map { (entity, fetch5m, fetch1d) ->
                        async {
                            semaphore.withPermit {
                                try {
                                    val reqNow = System.currentTimeMillis()
                                    val d5m = if (fetch5m) {
                                        async {
                                            fetchChartWithFallback(
                                                symbol = entity.symbol,
                                                interval = "5m",
                                                range = "1mo",
                                                cacheBuster = reqNow
                                            )?.let(::extractCandles).orEmpty().ifEmpty {
                                                fetchChartWithFallback(
                                                    symbol = entity.symbol,
                                                    interval = "5m",
                                                    range = "5d",
                                                    cacheBuster = reqNow + 2L
                                                )?.let(::extractCandles).orEmpty()
                                            }
                                        }
                                    } else null
                                    val d1d = if (fetch1d) {
                                        async {
                                            fetchChartWithFallback(
                                                symbol = entity.symbol,
                                                interval = "1d",
                                                range = "2y",
                                                cacheBuster = reqNow + 1L
                                            )?.let(::extractCandles).orEmpty().ifEmpty {
                                                fetchChartWithFallback(
                                                    symbol = entity.symbol,
                                                    interval = "1d",
                                                    range = "1y",
                                                    cacheBuster = reqNow + 3L
                                                )?.let(::extractCandles).orEmpty()
                                            }
                                        }
                                    } else null

                                    val bars5m = d5m?.await().orEmpty()
                                    val bars1d = d1d?.await().orEmpty()
                                    if (bars5m.isEmpty() && bars1d.isEmpty()) return@withPermit null

                                    entity.copy(
                                        intradayCandlesJson = if (bars5m.isNotEmpty()) {
                                            encodeCompactCandles(bars5m.takeLast(450))
                                        } else {
                                            entity.intradayCandlesJson
                                        },
                                        dailyCandlesJson = if (bars1d.isNotEmpty()) {
                                            encodeCompactCandles(bars1d.takeLast(320))
                                        } else {
                                            entity.dailyCandlesJson
                                        },
                                        dailySyncedMillis = reqNow
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (t: Throwable) {
                                    Log.w("MarketRepository", "OHLC fetch failed for ${entity.symbol}: ${t.message}")
                                    null
                                }
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w("MarketRepository", "OHLC hydration chunk aborted: ${t.message}")
                break
            }
            if (updatedBatch.isNotEmpty()) {
                try {
                    dao.upsertStocks(updatedBatch)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w("MarketRepository", "OHLC batch upsert failed: ${t.message}")
                    break
                }
            }
        }
    }

    private fun chartTtlMillis(period: ChartPeriodTimeframe): Long = when (period) {
        ChartPeriodTimeframe.D1, ChartPeriodTimeframe.W1 -> 120_000L
        ChartPeriodTimeframe.M1 -> 300_000L
        else -> 900_000L
    }

    suspend fun getCachedChartImmediately(
        symbol: String,
        period: ChartPeriodTimeframe
    ): PeriodChartData? = withContext(Dispatchers.IO) {
        val key = "$symbol|${period.name}"
        val mem = synchronized(chartCacheLock) { chartPeriodCache[key] }
        if (mem != null && mem.candles.isNotEmpty()) {
            return@withContext mem.copy(isFromCache = true)
        }
        val entity = offlineCacheDao?.getChartCandles(symbol, period.name) ?: return@withContext null
        val candles = decodeCandles(entity.candlesCompact)
        if (candles.isEmpty()) return@withContext null
        val loaded = PeriodChartData(
            period = period,
            candles = candles,
            previousClose = entity.previousClose,
            fetchedAtMillis = entity.syncedAtMillis,
            isFromCache = true
        )
        synchronized(chartCacheLock) { chartPeriodCache[key] = loaded }
        loaded
    }

    suspend fun fetchChartForPeriod(
        symbol: String,
        period: ChartPeriodTimeframe,
        forceRefresh: Boolean = false
    ): Result<PeriodChartData> = withContext(Dispatchers.IO) {
        val key = "$symbol|${period.name}"
        val now = System.currentTimeMillis()
        val ttl = chartTtlMillis(period)

        val mem = synchronized(chartCacheLock) { chartPeriodCache[key] }
        if (!forceRefresh && mem != null && mem.candles.isNotEmpty() && (now - mem.fetchedAtMillis) <= ttl) {
            return@withContext Result.success(mem)
        }

        val roomEntity = offlineCacheDao?.getChartCandles(symbol, period.name)
        val roomCandles = roomEntity?.let { decodeCandles(it.candlesCompact) }.orEmpty()
        if (!forceRefresh && roomEntity != null && roomCandles.isNotEmpty() && (now - roomEntity.syncedAtMillis) <= ttl) {
            val freshFromRoom = PeriodChartData(
                period = period,
                candles = roomCandles,
                previousClose = roomEntity.previousClose,
                fetchedAtMillis = roomEntity.syncedAtMillis,
                isFromCache = true
            )
            synchronized(chartCacheLock) { chartPeriodCache[key] = freshFromRoom }
            return@withContext Result.success(freshFromRoom)
        }

        val deferred = CompletableDeferred<Result<PeriodChartData>>()
        val existing = inFlightChartRequests.putIfAbsent(key, deferred)
        if (existing != null) {
            return@withContext existing.await()
        }

        try {
            val networkResult = fetchChartPeriodFromNetwork(symbol, period, now)
            val finalResult = if (networkResult.isSuccess) {
                val data = networkResult.getOrThrow()
                synchronized(chartCacheLock) { chartPeriodCache[key] = data }
                offlineCacheDao?.upsertChartCandles(listOf(data.toEntity(symbol)))
                Result.success(data)
            } else {
                when {
                    roomEntity != null && roomCandles.isNotEmpty() -> {
                        val fallback = PeriodChartData(
                            period = period,
                            candles = roomCandles,
                            previousClose = roomEntity.previousClose,
                            fetchedAtMillis = roomEntity.syncedAtMillis,
                            isFromCache = true
                        )
                        synchronized(chartCacheLock) { chartPeriodCache[key] = fallback }
                        Result.success(fallback)
                    }
                    mem != null && mem.candles.isNotEmpty() -> {
                        Result.success(mem.copy(isFromCache = true))
                    }
                    else -> networkResult
                }
            }
            deferred.complete(finalResult)
            finalResult
        } catch (t: Throwable) {
            deferred.complete(Result.failure(t))
            Result.failure(t)
        } finally {
            inFlightChartRequests.remove(key, deferred)
        }
    }

    suspend fun preloadChartTimeframesBatch(
        symbol: String,
        periods: List<ChartPeriodTimeframe>
    ) = withContext(Dispatchers.IO) {
        if (periods.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        val roomMap = offlineCacheDao?.getAllChartCandlesForSymbol(symbol)
            .orEmpty()
            .associateBy { it.periodKey }

        val toFetch = periods.distinct().filter { period ->
            val key = "$symbol|${period.name}"
            val ttl = chartTtlMillis(period)
            val memFresh = synchronized(chartCacheLock) {
                val mem = chartPeriodCache[key]
                mem != null && mem.candles.isNotEmpty() && (now - mem.fetchedAtMillis) <= ttl
            }
            if (memFresh) return@filter false
            val room = roomMap[period.name]
            val roomFresh = room != null && room.candlesCompact.length > 4 && (now - room.syncedAtMillis) <= ttl
            !roomFresh
        }
        if (toFetch.isEmpty()) return@withContext

        val semaphore = Semaphore(5)
        val fetchedEntities = coroutineScope {
            toFetch.map { period ->
                async {
                    semaphore.withPermit {
                        val key = "$symbol|${period.name}"
                        if (inFlightChartRequests.containsKey(key)) return@withPermit null
                        val res = fetchChartPeriodFromNetwork(symbol, period, System.currentTimeMillis())
                        res.getOrNull()?.let { data ->
                            synchronized(chartCacheLock) { chartPeriodCache[key] = data }
                            data.toEntity(symbol)
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (fetchedEntities.isNotEmpty()) {
            offlineCacheDao?.upsertChartCandles(fetchedEntities)
        }
    }

    fun chartIntervalCacheKey(
        period: ChartPeriodTimeframe,
        interval: ChartCandleInterval
    ): String = "${period.name}__${interval.name}"

    suspend fun getCachedChartForIntervalImmediately(
        symbol: String,
        period: ChartPeriodTimeframe,
        interval: ChartCandleInterval
    ): PeriodChartData? = withContext(Dispatchers.IO) {
        val periodKey = chartIntervalCacheKey(period, interval)
        val key = "$symbol|$periodKey"
        val mem = synchronized(chartCacheLock) { chartPeriodCache[key] }
        if (mem != null && mem.candles.isNotEmpty()) {
            return@withContext mem.copy(isFromCache = true)
        }
        val entity = offlineCacheDao?.getChartCandles(symbol, periodKey) ?: return@withContext null
        val candles = decodeCandles(entity.candlesCompact)
        if (candles.isEmpty()) return@withContext null
        val loaded = PeriodChartData(
            period = period,
            candles = candles,
            previousClose = entity.previousClose,
            fetchedAtMillis = entity.syncedAtMillis,
            isFromCache = true
        )
        synchronized(chartCacheLock) { chartPeriodCache[key] = loaded }
        loaded
    }

    suspend fun fetchChartForInterval(
        symbol: String,
        period: ChartPeriodTimeframe,
        interval: ChartCandleInterval,
        forceRefresh: Boolean = false
    ): Result<PeriodChartData> = withContext(Dispatchers.IO) {
        val periodKey = chartIntervalCacheKey(period, interval)
        val key = "$symbol|$periodKey"
        val now = System.currentTimeMillis()
        val ttl = if (interval.isIntraday) 120_000L else 900_000L

        val mem = synchronized(chartCacheLock) { chartPeriodCache[key] }
        if (!forceRefresh && mem != null && mem.candles.isNotEmpty() && (now - mem.fetchedAtMillis) <= ttl) {
            return@withContext Result.success(mem)
        }

        val roomEntity = offlineCacheDao?.getChartCandles(symbol, periodKey)
        val roomCandles = roomEntity?.let { decodeCandles(it.candlesCompact) }.orEmpty()
        if (!forceRefresh && roomEntity != null && roomCandles.isNotEmpty() && (now - roomEntity.syncedAtMillis) <= ttl) {
            val freshFromRoom = PeriodChartData(
                period = period,
                candles = roomCandles,
                previousClose = roomEntity.previousClose,
                fetchedAtMillis = roomEntity.syncedAtMillis,
                isFromCache = true
            )
            synchronized(chartCacheLock) { chartPeriodCache[key] = freshFromRoom }
            return@withContext Result.success(freshFromRoom)
        }

        val deferred = CompletableDeferred<Result<PeriodChartData>>()
        val existing = inFlightChartRequests.putIfAbsent(key, deferred)
        if (existing != null) {
            return@withContext existing.await()
        }

        try {
            val range = interval.yahooRangeFor(period)
            val networkResult = fetchChartCustomFromNetwork(
                symbol = symbol,
                period = period,
                intervalStr = interval.yahooInterval,
                rangeStr = range,
                label = interval.label,
                nowMillis = now
            )
            val finalResult = if (networkResult.isSuccess) {
                val data = networkResult.getOrThrow()
                synchronized(chartCacheLock) { chartPeriodCache[key] = data }
                offlineCacheDao?.upsertChartCandles(listOf(data.toEntityWithKey(symbol, periodKey)))
                Result.success(data)
            } else {
                when {
                    roomEntity != null && roomCandles.isNotEmpty() -> {
                        val fallback = PeriodChartData(
                            period = period,
                            candles = roomCandles,
                            previousClose = roomEntity.previousClose,
                            fetchedAtMillis = roomEntity.syncedAtMillis,
                            isFromCache = true
                        )
                        synchronized(chartCacheLock) { chartPeriodCache[key] = fallback }
                        Result.success(fallback)
                    }
                    mem != null && mem.candles.isNotEmpty() -> {
                        Result.success(mem.copy(isFromCache = true))
                    }
                    else -> networkResult
                }
            }
            deferred.complete(finalResult)
            finalResult
        } catch (t: Throwable) {
            deferred.complete(Result.failure(t))
            Result.failure(t)
        } finally {
            inFlightChartRequests.remove(key, deferred)
        }
    }

    suspend fun preloadChartIntervalsBatch(
        symbol: String,
        period: ChartPeriodTimeframe,
        intervals: List<ChartCandleInterval>
    ) = withContext(Dispatchers.IO) {
        if (intervals.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        val roomMap = offlineCacheDao?.getAllChartCandlesForSymbol(symbol)
            .orEmpty()
            .associateBy { it.periodKey }

        val toFetch = intervals.distinct().filter { interval ->
            val periodKey = chartIntervalCacheKey(period, interval)
            val key = "$symbol|$periodKey"
            val ttl = if (interval.isIntraday) 120_000L else 900_000L
            val memFresh = synchronized(chartCacheLock) {
                val mem = chartPeriodCache[key]
                mem != null && mem.candles.isNotEmpty() && (now - mem.fetchedAtMillis) <= ttl
            }
            if (memFresh) return@filter false
            val room = roomMap[periodKey]
            val roomFresh = room != null && room.candlesCompact.length > 4 && (now - room.syncedAtMillis) <= ttl
            !roomFresh
        }
        if (toFetch.isEmpty()) return@withContext

        val semaphore = Semaphore(3)
        val fetchedEntities = coroutineScope {
            toFetch.map { interval ->
                async {
                    semaphore.withPermit {
                        val periodKey = chartIntervalCacheKey(period, interval)
                        val key = "$symbol|$periodKey"
                        if (inFlightChartRequests.containsKey(key)) return@withPermit null
                        val res = fetchChartCustomFromNetwork(
                            symbol = symbol,
                            period = period,
                            intervalStr = interval.yahooInterval,
                            rangeStr = interval.yahooRangeFor(period),
                            label = interval.label,
                            nowMillis = System.currentTimeMillis()
                        )
                        res.getOrNull()?.let { data ->
                            synchronized(chartCacheLock) { chartPeriodCache[key] = data }
                            data.toEntityWithKey(symbol, periodKey)
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (fetchedEntities.isNotEmpty()) {
            offlineCacheDao?.upsertChartCandles(fetchedEntities)
        }
    }

    private suspend fun fetchChartPeriodFromNetwork(
        symbol: String,
        period: ChartPeriodTimeframe,
        nowMillis: Long
    ): Result<PeriodChartData> = fetchChartCustomFromNetwork(
        symbol = symbol,
        period = period,
        intervalStr = period.interval,
        rangeStr = period.range,
        label = period.label,
        nowMillis = nowMillis
    )

    private suspend fun fetchChartCustomFromNetwork(
        symbol: String,
        period: ChartPeriodTimeframe,
        intervalStr: String,
        rangeStr: String,
        label: String,
        nowMillis: Long
    ): Result<PeriodChartData> = runCatching {
        val preferredTarget = resolvedYahooSymbolCache[symbol] ?: symbol
        val result = fetchChartWithFallback(
            symbol = preferredTarget,
            interval = intervalStr,
            range = rangeStr,
            cacheBuster = nowMillis
        )
        val directCandles = result?.let(::extractCandles).orEmpty()
        if (directCandles.isNotEmpty()) {
            val prev = result?.meta?.previousClose
                ?: result?.meta?.chartPreviousClose
                ?: directCandles.first().open
            return@runCatching PeriodChartData(
                period = period,
                candles = directCandles,
                previousClose = prev,
                fetchedAtMillis = nowMillis,
                isFromCache = false
            )
        }

        val ticker = symbol.substringBefore('.')
        val preferredSuffix = if (symbol.endsWith(".BO", ignoreCase = true)) "BO" else "NS"
        val fallbackSuffix = if (preferredSuffix == "NS") "BO" else "NS"
        val candidateSymbols = buildList {
            resolveYahooSymbol(ticker = ticker, preferredExchange = preferredSuffix)?.let(::add)
            add("$ticker.$fallbackSuffix")
        }.distinct().filter { it != preferredTarget }

        for (candidate in candidateSymbols) {
            val resolvedResult = fetchChartWithFallback(
                symbol = candidate,
                interval = intervalStr,
                range = rangeStr,
                cacheBuster = nowMillis + 10L
            )
            val resolvedCandles = resolvedResult?.let(::extractCandles).orEmpty()
            if (resolvedCandles.isNotEmpty()) {
                resolvedYahooSymbolCache[symbol] = candidate
                val prev = resolvedResult?.meta?.previousClose
                    ?: resolvedResult?.meta?.chartPreviousClose
                    ?: resolvedCandles.first().open
                return@runCatching PeriodChartData(
                    period = period,
                    candles = resolvedCandles,
                    previousClose = prev,
                    fetchedAtMillis = nowMillis,
                    isFromCache = false
                )
            }
        }
        error("Empty chart response for $symbol ($label)")
    }

    private fun PeriodChartData.toEntity(symbol: String): CachedChartCandlesEntity =
        toEntityWithKey(symbol, period.name)

    private fun PeriodChartData.toEntityWithKey(
        symbol: String,
        periodKey: String
    ): CachedChartCandlesEntity {
        val trimmed = if (candles.size > 600) candles.takeLast(600) else candles
        return CachedChartCandlesEntity(
            symbol = symbol,
            periodKey = periodKey,
            candlesCompact = encodeCompactCandles(trimmed),
            previousClose = previousClose,
            lastPrice = trimmed.lastOrNull()?.close ?: previousClose,
            syncedAtMillis = fetchedAtMillis
        )
    }

    suspend fun fetchCandlesForTimeframe(
        symbol: String,
        timeframe: ChartTimeframe
    ): Result<List<OhlcCandle>> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            val preferredTarget = resolvedYahooSymbolCache[symbol] ?: symbol
            val direct = fetchChartWithFallback(
                symbol = preferredTarget,
                interval = timeframe.interval,
                range = timeframe.range,
                cacheBuster = now
            )?.let(::extractCandles).orEmpty()

            if (direct.isNotEmpty()) return@runCatching direct

            // Fallback lookup for BSE/renamed tickers where Yahoo uses scrip code or alternate exchange
            val ticker = symbol.substringBefore('.')
            val preferredSuffix = if (symbol.endsWith(".BO", ignoreCase = true)) "BO" else "NS"
            val fallbackSuffix = if (preferredSuffix == "NS") "BO" else "NS"
            val candidates = buildList {
                resolveYahooSymbol(ticker, preferredExchange = preferredSuffix)?.let(::add)
                add("$ticker.$fallbackSuffix")
            }.distinct().filter { it != preferredTarget }

            for (candidate in candidates) {
                val resolved = fetchChartWithFallback(
                    symbol = candidate,
                    interval = timeframe.interval,
                    range = timeframe.range,
                    cacheBuster = now + 10L
                )?.let(::extractCandles).orEmpty()
                if (resolved.isNotEmpty()) {
                    resolvedYahooSymbolCache[symbol] = candidate
                    return@runCatching resolved
                }
            }

            error("Empty chart response for $symbol")
        }
    }

    private suspend fun resolveYahooSymbol(ticker: String, preferredExchange: String): String? {
        val searchResult = runCatching { api.searchSymbols(query = ticker) }.getOrNull()
            ?: runCatching { fallbackApi.searchSymbols(query = ticker) }.getOrNull()
            ?: return null
        val quotes = searchResult.quotes.orEmpty()
        return quotes.firstOrNull { it.symbol?.endsWith(".$preferredExchange", ignoreCase = true) == true }?.symbol
            ?: quotes.firstOrNull {
                val sym = it.symbol.orEmpty()
                sym.endsWith(".NS", ignoreCase = true) || sym.endsWith(".BO", ignoreCase = true)
            }?.symbol
    }

    private suspend fun fetchChartWithFallback(
        symbol: String,
        interval: String,
        range: String,
        cacheBuster: Long
    ): ChartResult? {
        val primary = runCatching {
            api.getChart(
                symbol = symbol,
                interval = interval,
                range = range,
                includePrePost = false,
                cacheBuster = cacheBuster
            ).chart?.result?.firstOrNull()
        }.getOrNull()
        if (primary != null) return primary

        return runCatching {
            fallbackApi.getChart(
                symbol = symbol,
                interval = interval,
                range = range,
                includePrePost = false,
                cacheBuster = cacheBuster + 1L
            ).chart?.result?.firstOrNull()
        }.getOrNull()
    }

    private fun parseStockEntityForTimeframe(
        metaSpec: StockMetadata,
        result: ChartResult,
        timeframe: ChartTimeframe,
        nowMillis: Long,
        existing: StockSnapshotEntity? = null,
        dailyResult: ChartResult? = null,
        intraday5mResult: ChartResult? = null
    ): StockSnapshotEntity? {
        val meta = result.meta ?: return null
        val allCandles = extractCandles(result)
        if (allCandles.isEmpty() && meta.regularMarketPrice == null) return null

        val lastPrice = meta.regularMarketPrice
            ?: allCandles.lastOrNull()?.close
            ?: return null

        val sessionCandles: List<OhlcCandle>
        val prevClose: Double
        val openPrice: Double
        val dayHigh: Double
        val dayLow: Double
        val volume: Long
        val weekAvgVolume: Long

        if (timeframe.isIntraday) {
            val byIstDay = allCandles.groupBy { (it.timestampSec + 19800L) / 86400L }
                .toSortedMap()

            val dayKeys = byIstDay.keys.toList()
            val todayCandles = if (dayKeys.isNotEmpty()) byIstDay[dayKeys.last()].orEmpty() else allCandles
            val priorDayKeys = if (dayKeys.size > 1) dayKeys.dropLast(1) else emptyList()

            sessionCandles = allCandles.takeLast(80)

            val prevDayClose = if (priorDayKeys.isNotEmpty()) {
                byIstDay[priorDayKeys.last()]?.lastOrNull()?.close
            } else null
            prevClose = prevDayClose
                ?: meta.previousClose
                ?: meta.chartPreviousClose
                ?: todayCandles.firstOrNull()?.open
                ?: lastPrice

            openPrice = todayCandles.firstOrNull()?.open ?: prevClose
            dayHigh = meta.regularMarketDayHigh ?: todayCandles.maxOfOrNull { it.high } ?: lastPrice
            dayLow = meta.regularMarketDayLow ?: todayCandles.minOfOrNull { it.low } ?: lastPrice

            val todayCandleVolSum = todayCandles.sumOf { it.volume }
            volume = (meta.regularMarketVolume ?: todayCandleVolSum).coerceAtLeast(todayCandleVolSum)

            val elapsedBars = todayCandles.size
            val priorPaceVolumes = priorDayKeys
                .takeLast(5)
                .mapNotNull { key ->
                    val dayBars = byIstDay[key].orEmpty()
                    if (dayBars.isEmpty()) return@mapNotNull null
                    val slice = if (elapsedBars > 0 && elapsedBars < dayBars.size) {
                        dayBars.take(elapsedBars)
                    } else {
                        dayBars
                    }
                    slice.sumOf { it.volume }.takeIf { it > 0L }
                }
            weekAvgVolume = if (priorPaceVolumes.isNotEmpty()) {
                priorPaceVolumes.average().toLong().coerceAtLeast(1L)
            } else {
                volume.coerceAtLeast(1L)
            }
        } else {
            sessionCandles = allCandles.takeLast(80)
            val latestCandle = allCandles.lastOrNull()
            val priorCandle = if (allCandles.size >= 2) allCandles[allCandles.size - 2] else null

            prevClose = priorCandle?.close
                ?: meta.previousClose
                ?: meta.chartPreviousClose
                ?: latestCandle?.open
                ?: lastPrice
            openPrice = latestCandle?.open ?: prevClose
            dayHigh = meta.regularMarketDayHigh ?: latestCandle?.high ?: lastPrice
            dayLow = meta.regularMarketDayLow ?: latestCandle?.low ?: lastPrice
            volume = meta.regularMarketVolume ?: latestCandle?.volume ?: 0L

            val priorBarVolumes = allCandles.dropLast(1).takeLast(5)
                .map { it.volume }
                .filter { it > 0L }
            weekAvgVolume = if (priorBarVolumes.isNotEmpty()) {
                priorBarVolumes.average().toLong().coerceAtLeast(1L)
            } else {
                volume.coerceAtLeast(1L)
            }
        }

        val w52High = max(meta.fiftyTwoWeekHigh ?: dayHigh, max(dayHigh, lastPrice))
        val w52Low = min(meta.fiftyTwoWeekLow ?: dayLow, min(dayLow, lastPrice)).coerceAtLeast(0.01)
        val quoteTimestampMillis = meta.regularMarketTime?.takeIf { it > 0L }?.times(1000L) ?: nowMillis

        val serializable = sessionCandles.map {
            SerializableCandle(it.timestampSec, it.open, it.high, it.low, it.close, it.volume)
        }

        val intradayCandlesJson = when {
            timeframe == ChartTimeframe.M5 -> encodeCandles(allCandles.takeLast(375))
            intraday5mResult != null -> encodeCandles(extractCandles(intraday5mResult).takeLast(375))
            existing != null && existing.intradayCandlesJson != "[]" -> existing.intradayCandlesJson
            else -> encodeCandles(allCandles.takeLast(375))
        }

        val (dailyCandlesJson, dailySyncedMillis) = when {
            timeframe == ChartTimeframe.D1 -> encodeCandles(allCandles.takeLast(90)) to nowMillis
            dailyResult != null -> {
                val dailyList = extractCandles(dailyResult).takeLast(90)
                if (dailyList.isNotEmpty()) encodeCandles(dailyList) to nowMillis
                else (existing?.dailyCandlesJson ?: "[]") to (existing?.dailySyncedMillis ?: 0L)
            }
            existing != null && existing.dailyCandlesJson != "[]" -> existing.dailyCandlesJson to existing.dailySyncedMillis
            else -> "[]" to 0L
        }

        return StockSnapshotEntity(
            symbol = metaSpec.symbol,
            lastPrice = lastPrice,
            previousClose = prevClose,
            openPrice = openPrice,
            dayHigh = dayHigh,
            dayLow = dayLow,
            week52High = w52High,
            week52Low = w52Low,
            volume = volume,
            weekAvgVolume = weekAvgVolume,
            candlesJson = json.encodeToString(serializable),
            lastUpdatedMillis = max(nowMillis, quoteTimestampMillis),
            intradayCandlesJson = intradayCandlesJson,
            dailyCandlesJson = dailyCandlesJson,
            dailySyncedMillis = dailySyncedMillis,
            ticker = metaSpec.ticker,
            companyName = metaSpec.companyName,
            exchange = metaSpec.exchange,
            sector = metaSpec.sector,
            marketCapCr = metaSpec.marketCapCr,
            peRatio = metaSpec.fundamentals.peRatio,
            roePct = metaSpec.fundamentals.roePct,
            qoqGrowthPct = metaSpec.fundamentals.qoqGrowthPct,
            qoqYoyGrowthPct = metaSpec.fundamentals.qoqYoyGrowthPct,
            ttmGrowthPct = metaSpec.fundamentals.ttmGrowthPct,
            yoyGrowthPct = metaSpec.fundamentals.yoyGrowthPct,
            roicPct = existing?.roicPct ?: metaSpec.fundamentals.roicPct,
            debtToEquity = existing?.debtToEquity ?: metaSpec.fundamentals.debtToEquity,
            operatingMarginPct = existing?.operatingMarginPct ?: metaSpec.fundamentals.operatingMarginPct,
            netMarginPct = existing?.netMarginPct ?: metaSpec.fundamentals.netMarginPct,
            ebitdaMarginPct = existing?.ebitdaMarginPct ?: metaSpec.fundamentals.ebitdaMarginPct,
            activeTimeframeName = timeframe.name
        )
    }

    private fun resolveMetadata(entity: StockSnapshotEntity): StockMetadata {
        val curated = MarketUniverse.findMetadata(entity.symbol, entity.ticker)
        val ticker = entity.ticker.ifBlank {
            curated?.ticker ?: entity.symbol.substringBefore('.')
        }
        val exchange = entity.exchange.ifBlank {
            if (entity.symbol.endsWith(".BO")) "BSE" else "NSE"
        }
        val marketCapCr = entity.marketCapCr.takeIf { it > 0L } ?: curated?.marketCapCr ?: 0L
        val category = when {
            curated != null -> curated.marketCapCategory
            marketCapCr >= 20_000L -> MarketCapCategory.LARGE
            marketCapCr >= 5_000L -> MarketCapCategory.MID
            else -> MarketCapCategory.SMALL
        }
        val hasLiveGranular = entity.salesTtmGrowthPct != null ||
            entity.profitTtmGrowthPct != null ||
            entity.epsTtmGrowthPct != null ||
            entity.ebitdaTtmGrowthPct != null ||
            entity.roicPct != null ||
            entity.debtToEquity != null ||
            entity.ebitdaMarginPct != null
        val cf = curated?.fundamentals
        val fundamentals = if (cf != null && !hasLiveGranular) {
            cf
        } else {
            FundamentalMetrics(
                qoqGrowthPct = entity.qoqGrowthPct,
                qoqYoyGrowthPct = entity.qoqYoyGrowthPct,
                ttmGrowthPct = entity.ttmGrowthPct,
                yoyGrowthPct = entity.yoyGrowthPct,
                peRatio = entity.peRatio,
                roePct = entity.roePct,
                salesQoqGrowthPct = entity.salesQoqGrowthPct ?: cf?.salesQoqGrowthPct,
                salesQoqYoyGrowthPct = entity.salesQoqYoyGrowthPct ?: cf?.salesQoqYoyGrowthPct,
                salesTtmGrowthPct = entity.salesTtmGrowthPct ?: cf?.salesTtmGrowthPct,
                salesYoyGrowthPct = entity.salesYoyGrowthPct ?: cf?.salesYoyGrowthPct,
                profitQoqGrowthPct = entity.profitQoqGrowthPct ?: cf?.profitQoqGrowthPct,
                profitQoqYoyGrowthPct = entity.profitQoqYoyGrowthPct ?: cf?.profitQoqYoyGrowthPct,
                profitTtmGrowthPct = entity.profitTtmGrowthPct ?: cf?.profitTtmGrowthPct,
                profitYoyGrowthPct = entity.profitYoyGrowthPct ?: cf?.profitYoyGrowthPct,
                epsQoqGrowthPct = entity.epsQoqGrowthPct ?: cf?.epsQoqGrowthPct,
                epsQoqYoyGrowthPct = entity.epsQoqYoyGrowthPct ?: cf?.epsQoqYoyGrowthPct,
                epsTtmGrowthPct = entity.epsTtmGrowthPct ?: cf?.epsTtmGrowthPct,
                epsYoyGrowthPct = entity.epsYoyGrowthPct ?: cf?.epsYoyGrowthPct,
                ebitdaQoqGrowthPct = entity.ebitdaQoqGrowthPct ?: cf?.ebitdaQoqGrowthPct,
                ebitdaQoqYoyGrowthPct = entity.ebitdaQoqYoyGrowthPct ?: cf?.ebitdaQoqYoyGrowthPct,
                ebitdaTtmGrowthPct = entity.ebitdaTtmGrowthPct ?: cf?.ebitdaTtmGrowthPct,
                ebitdaYoyGrowthPct = entity.ebitdaYoyGrowthPct ?: cf?.ebitdaYoyGrowthPct,
                roicPct = entity.roicPct ?: cf?.roicPct,
                debtToEquity = entity.debtToEquity ?: cf?.debtToEquity,
                operatingMarginPct = entity.operatingMarginPct ?: cf?.operatingMarginPct,
                netMarginPct = entity.netMarginPct ?: cf?.netMarginPct,
                ebitdaMarginPct = entity.ebitdaMarginPct ?: cf?.ebitdaMarginPct
            )
        }
        val effectiveAvgVol = max(
            entity.weekAvgVolume,
            max(entity.dailyWeekAvgVolume, entity.fifteenDayAvgVolume)
        )
        val dynamicMtf = resolveDynamicMtfLeverage(
            curatedMtf = curated?.mtfLeverage,
            marketCapCr = marketCapCr,
            lastPrice = entity.lastPrice,
            volume = entity.volume,
            effectiveAvgVol = effectiveAvgVol
        )
        val dynamicMostBought = resolveDynamicMostBought(
            curatedMostBought = curated?.isGrowwMostBought == true,
            marketCapCr = marketCapCr,
            lastPrice = entity.lastPrice,
            previousClose = entity.previousClose,
            volume = entity.volume,
            effectiveAvgVol = effectiveAvgVol
        )
        return StockMetadata(
            symbol = entity.symbol,
            ticker = ticker,
            companyName = entity.companyName.ifBlank { curated?.companyName ?: ticker },
            sector = entity.sector.ifBlank { curated?.sector ?: "Others" },
            marketCapCategory = category,
            marketCapCr = marketCapCr,
            fundamentals = fundamentals,
            isGrowwMostBought = dynamicMostBought,
            mostBoughtRank = curated?.mostBoughtRank ?: Int.MAX_VALUE,
            mtfLeverage = dynamicMtf,
            exchange = exchange
        )
    }

    private fun resolveDynamicMtfLeverage(
        curatedMtf: Int?,
        marketCapCr: Long,
        lastPrice: Double,
        volume: Long,
        effectiveAvgVol: Long
    ): Int? {
        if (curatedMtf != null) return curatedMtf
        if (lastPrice < 10.0 || marketCapCr < 500L) return null
        val tradedValueInr = lastPrice * volume.toDouble()
        val hasActivity = volume > 0L || effectiveAvgVol > 0L
        return when {
            marketCapCr >= 20_000L && hasActivity -> 5
            marketCapCr >= 2_500L && (tradedValueInr >= 5_000_000.0 || effectiveAvgVol >= 25_000L || volume >= 25_000L) -> 4
            marketCapCr >= 500L && (tradedValueInr >= 5_000_000.0 || effectiveAvgVol >= 50_000L || volume >= 50_000L) -> 3
            else -> null
        }
    }

    private fun resolveDynamicMostBought(
        curatedMostBought: Boolean,
        marketCapCr: Long,
        lastPrice: Double,
        previousClose: Double,
        volume: Long,
        effectiveAvgVol: Long
    ): Boolean {
        if (curatedMostBought) return true
        if (lastPrice < 5.0) return false
        val tradedValueInr = lastPrice * volume.toDouble()
        val changePct = if (previousClose > 0.0) ((lastPrice - previousClose) / previousClose) * 100.0 else 0.0
        return tradedValueInr >= 10_000_000.0 ||
            volume >= 100_000L ||
            effectiveAvgVol >= 150_000L ||
            (changePct > 0.0 && volume >= 25_000L && marketCapCr >= 250L)
    }

    private fun hasAtLeastCandles(raw: String, minCount: Int): Boolean {
        if (raw.length <= 4) return false
        val trimmed = raw.trimStart()
        if (trimmed.isEmpty() || trimmed == "[]") return false
        if (trimmed[0] != '[') {
            var count = 1
            for (i in trimmed.indices) {
                if (trimmed[i] == ';') {
                    count++
                    if (count >= minCount) return true
                }
            }
            return count >= minCount
        }
        return decodeCandles(raw).size >= minCount
    }

    private fun encodeCandles(candles: List<OhlcCandle>): String {
        val serializable = candles.map {
            SerializableCandle(it.timestampSec, it.open, it.high, it.low, it.close, it.volume)
        }
        return json.encodeToString(serializable)
    }

    internal fun encodeCompactCandles(candles: List<OhlcCandle>): String {
        if (candles.isEmpty()) return "[]"
        val sb = StringBuilder(candles.size * 38)
        for (i in candles.indices) {
            if (i > 0) sb.append(';')
            val c = candles[i]
            sb.append(c.timestampSec).append(',')
            appendRounded2(sb, c.open)
            sb.append(',')
            appendRounded2(sb, c.high)
            sb.append(',')
            appendRounded2(sb, c.low)
            sb.append(',')
            appendRounded2(sb, c.close)
            sb.append(',').append(c.volume)
        }
        return sb.toString()
    }

    private fun appendRounded2(sb: StringBuilder, value: Double) {
        if (!value.isFinite()) {
            sb.append('0')
            return
        }
        val scaled = (value * 100.0).roundToLong()
        if (scaled < 0L) sb.append('-')
        val absScaled = abs(scaled)
        val whole = absScaled / 100L
        val frac = (absScaled % 100L).toInt()
        sb.append(whole)
        if (frac != 0) {
            sb.append('.')
            if (frac < 10) {
                sb.append('0').append(frac)
            } else if (frac % 10 == 0) {
                sb.append(frac / 10)
            } else {
                sb.append(frac)
            }
        }
    }

    private fun decodeCandlesCached(symbol: String, kind: String, raw: String): List<OhlcCandle> {
        if (raw.length <= 4) return emptyList()
        val key = "$symbol|$kind"
        val cached = synchronized(cacheLock) { decodedCandleCache[key] }
        if (cached != null && (cached.first === raw || cached.first == raw)) {
            return cached.second
        }
        val decoded = decodeCandles(raw)
        synchronized(cacheLock) {
            decodedCandleCache[key] = raw to decoded
        }
        return decoded
    }

    internal fun decodeCandles(raw: String): List<OhlcCandle> {
        val len = raw.length
        var start = 0
        while (start < len && raw[start] <= ' ') start++
        var end = len
        while (end > start && raw[end - 1] <= ' ') end--
        if (start >= end) return emptyList()
        if (end - start == 2 && raw[start] == '[' && raw[start + 1] == ']') return emptyList()
        if (raw[start] == '[') {
            val slice = if (start == 0 && end == len) raw else raw.substring(start, end)
            return runCatching {
                json.decodeFromString<List<SerializableCandle>>(slice).map {
                    OhlcCandle(it.timestampSec, it.open, it.high, it.low, it.close, it.volume)
                }
            }.getOrDefault(emptyList())
        }

        // Count semicolons to pre-size result list cleanly without intermediate splits
        var estimatedRows = 1
        for (k in start until end) {
            if (raw[k] == ';') estimatedRows++
        }
        val result = ArrayList<OhlcCandle>(estimatedRows)
        var rowStart = start
        while (rowStart < end) {
            val semi = raw.indexOf(';', rowStart)
            val rowEnd = if (semi == -1 || semi > end) end else semi
            if (rowEnd > rowStart) {
                val c1 = raw.indexOf(',', rowStart)
                if (c1 in rowStart until rowEnd) {
                    val c2 = raw.indexOf(',', c1 + 1)
                    if (c2 in (c1 + 1) until rowEnd) {
                        val c3 = raw.indexOf(',', c2 + 1)
                        if (c3 in (c2 + 1) until rowEnd) {
                            val c4 = raw.indexOf(',', c3 + 1)
                            if (c4 in (c3 + 1) until rowEnd) {
                                val c5 = raw.indexOf(',', c4 + 1)
                                if (c5 in (c4 + 1) until rowEnd) {
                                    val nextComma = raw.indexOf(',', c5 + 1)
                                    val volEnd = if (nextComma in (c5 + 1) until rowEnd) nextComma else rowEnd
                                    val ts = parseFastLong(raw, rowStart, c1)
                                    val o = parseFastDouble(raw, c1 + 1, c2)
                                    val h = parseFastDouble(raw, c2 + 1, c3)
                                    val l = parseFastDouble(raw, c3 + 1, c4)
                                    val c = parseFastDouble(raw, c4 + 1, c5)
                                    val v = parseFastLong(raw, c5 + 1, volEnd) ?: 0L
                                    if (ts != null && o != null && h != null && l != null && c != null) {
                                        result.add(OhlcCandle(ts, o, h, l, c, v))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            rowStart = if (semi == -1 || semi >= end) end else semi + 1
        }
        return result
    }

    private fun parseFastLong(s: String, start: Int, end: Int): Long? {
        var i = start
        while (i < end && s[i] <= ' ') i++
        var e = end
        while (e > i && s[e - 1] <= ' ') e--
        if (i >= e) return null
        var neg = false
        val first = s[i]
        if (first == '-') {
            neg = true
            i++
        } else if (first == '+') {
            i++
        }
        if (i >= e) return null
        var acc = 0L
        while (i < e) {
            val d = s[i] - '0'
            if (d !in 0..9) return null
            acc = acc * 10L + d
            i++
        }
        return if (neg) -acc else acc
    }

    private fun parseFastDouble(s: String, start: Int, end: Int): Double? {
        var i = start
        while (i < end && s[i] <= ' ') i++
        var e = end
        while (e > i && s[e - 1] <= ' ') e--
        if (i >= e) return null
        val trimStart = i
        val trimEnd = e
        var neg = false
        val first = s[i]
        if (first == '-') {
            neg = true
            i++
        } else if (first == '+') {
            i++
        }
        if (i >= e) return null
        var intPart = 0.0
        var hasDigits = false
        while (i < e) {
            val ch = s[i]
            if (ch in '0'..'9') {
                intPart = intPart * 10.0 + (ch - '0')
                hasDigits = true
                i++
            } else if (ch == '.') {
                i++
                var fracPart = 0.0
                var div = 10.0
                while (i < e) {
                    val fc = s[i]
                    if (fc in '0'..'9') {
                        fracPart += (fc - '0') / div
                        div *= 10.0
                        hasDigits = true
                        i++
                    } else if (fc == 'e' || fc == 'E') {
                        return s.substring(trimStart, trimEnd).toDoubleOrNull()
                    } else {
                        return null
                    }
                }
                if (!hasDigits) return null
                val v = intPart + fracPart
                return if (neg) -v else v
            } else if (ch == 'e' || ch == 'E') {
                return s.substring(trimStart, trimEnd).toDoubleOrNull()
            } else {
                return null
            }
        }
        if (!hasDigits) return null
        return if (neg) -intPart else intPart
    }

    private fun extractCandles(result: ChartResult): List<OhlcCandle> {
        val timestamps = result.timestamp ?: return emptyList()
        val quote = result.indicators?.quote?.firstOrNull() ?: return emptyList()
        val opens = quote.open.orEmpty()
        val highs = quote.high.orEmpty()
        val lows = quote.low.orEmpty()
        val closes = quote.close.orEmpty()
        val volumes = quote.volume.orEmpty()

        val list = ArrayList<OhlcCandle>(timestamps.size)
        for (i in timestamps.indices) {
            val o = opens.getOrNull(i)
            val h = highs.getOrNull(i)
            val l = lows.getOrNull(i)
            val c = closes.getOrNull(i)
            val v = volumes.getOrNull(i) ?: 0L
            if (o != null && h != null && l != null && c != null && o > 0 && c > 0) {
                list.add(OhlcCandle(timestamps[i], o, h, l, c, v))
            }
        }
        return list
    }

    private fun StockSnapshotEntity.toDomain(
        meta: StockMetadata,
        isFromCache: Boolean
    ): IntradayStock {
        val volumeVsWeekAvgPct = if (weekAvgVolume > 0L) {
            ((volume - weekAvgVolume).toDouble() / weekAvgVolume.toDouble()) * 100.0
        } else 0.0

        val effective52WHigh = max(week52High, max(dayHigh, lastPrice))
        val effective52WLow = min(week52Low, min(dayLow, lastPrice)).coerceAtLeast(0.01)

        val downFrom52WHighPct = if (effective52WHigh > 0.0) {
            ((lastPrice - effective52WHigh) / effective52WHigh) * 100.0
        } else 0.0
        val upFrom52WLowPct = if (effective52WLow > 0.0) {
            ((lastPrice - effective52WLow) / effective52WLow) * 100.0
        } else 0.0

        val hasMainCandles = candlesJson.length > 4
        val hasIntradayPayload = intradayCandlesJson.length > 4
        val hasDailyPayload = dailyCandlesJson.length > 4
        val hasCandlePayload = hasMainCandles || hasIntradayPayload || hasDailyPayload

        val candles: List<OhlcCandle>
        val oneDayAgoVol: Long
        val dailyWeekAvgVol: Long
        val fifteenDayAvgVol: Long
        val oneMonthAvgVol: Long
        val candlesMap: Map<ChartTimeframe, List<OhlcCandle>>
        val priceCandlesMap: Map<PriceIndicatorTimeframe, List<OhlcCandle>>
        val technicals: TechnicalSummary
        val technicalsMap: Map<ChartTimeframe, TechnicalSummary>
        val maSignalsMap: Map<ChartTimeframe, Long>

        if (hasCandlePayload) {
            val mainCandles = if (hasMainCandles) decodeCandlesCached(symbol, "main", candlesJson) else emptyList()
            val rawIntraday5m = if (hasIntradayPayload) {
                decodeCandlesCached(symbol, "intraday", intradayCandlesJson)
            } else if (mainCandles.isNotEmpty() && activeTimeframeName != ChartTimeframe.D1.name && activeTimeframeName != ChartTimeframe.W1.name) {
                mainCandles
            } else {
                emptyList()
            }
            val rawDaily = if (hasDailyPayload) decodeCandlesCached(symbol, "daily", dailyCandlesJson) else emptyList()

            val todayIstDay = (lastUpdatedMillis / 1000L + 19800L) / 86400L
            val dow = ((todayIstDay + 4L) % 7L).toInt() // 0=Sun..6=Sat (1970-01-01 was Thu)
            val isTradingWeekday = dow in 1..5

            if (rawDaily.isNotEmpty()) {
                var endExclusive = rawDaily.size
                while (endExclusive > 0 && ((rawDaily[endExclusive - 1].timestampSec + 19800L) / 86400L) >= todayIstDay) {
                    endExclusive--
                }
                if (endExclusive == 0 && rawDaily.size > 1) {
                    endExclusive = rawDaily.size - 1
                }
                oneDayAgoVol = if (endExclusive > 0) rawDaily[endExclusive - 1].volume else weekAvgVolume

                var sum5 = 0L; var cnt5 = 0
                var sum15 = 0L; var cnt15 = 0
                var sum22 = 0L; var cnt22 = 0
                val lookbackStart = (endExclusive - 22).coerceAtLeast(0)
                var posFromEnd = 0
                for (idx in (endExclusive - 1) downTo lookbackStart) {
                    val v = rawDaily[idx].volume
                    posFromEnd++
                    if (v > 0L) {
                        if (posFromEnd <= 5) { sum5 += v; cnt5++ }
                        if (posFromEnd <= 15) { sum15 += v; cnt15++ }
                        sum22 += v; cnt22++
                    }
                }
                dailyWeekAvgVol = if (cnt5 > 0) sum5 / cnt5 else weekAvgVolume
                fifteenDayAvgVol = if (cnt15 > 0) sum15 / cnt15 else dailyWeekAvgVol
                oneMonthAvgVol = if (cnt22 > 0) sum22 / cnt22 else fifteenDayAvgVol
            } else {
                oneDayAgoVol = oneDayAgoVolume.takeIf { it > 0L } ?: weekAvgVolume
                dailyWeekAvgVol = dailyWeekAvgVolume.takeIf { it > 0L } ?: weekAvgVolume
                fifteenDayAvgVol = fifteenDayAvgVolume.takeIf { it > 0L } ?: dailyWeekAvgVol
                oneMonthAvgVol = oneMonthAvgVolume.takeIf { it > 0L } ?: fifteenDayAvgVol
            }

            val liveDailyCandles = if (rawDaily.isNotEmpty()) {
                val lastDaily = rawDaily.last()
                val lastDailyIst = (lastDaily.timestampSec + 19800L) / 86400L
                val liveBar = OhlcCandle(
                    timestampSec = lastUpdatedMillis / 1000L,
                    open = openPrice,
                    high = max(dayHigh, lastPrice),
                    low = min(dayLow, lastPrice),
                    close = lastPrice,
                    volume = max(volume, lastDaily.volume)
                )
                when {
                    lastDailyIst == todayIstDay -> {
                        val copy = ArrayList<OhlcCandle>(rawDaily.size)
                        for (i in 0 until rawDaily.lastIndex) copy.add(rawDaily[i])
                        copy.add(liveBar)
                        copy
                    }
                    isTradingWeekday && lastDailyIst < todayIstDay -> {
                        val copy = ArrayList<OhlcCandle>(rawDaily.size + 1)
                        copy.addAll(rawDaily)
                        copy.add(liveBar)
                        copy
                    }
                    else -> rawDaily
                }
            } else {
                emptyList()
            }

            // Store ONLY base timeframes (M5 & D1) in priceCandlesMap; PriceIndicatorCalculator derives M15/M30/H1 & W1/MO1 on demand.
            val pMap = EnumMap<PriceIndicatorTimeframe, List<OhlcCandle>>(PriceIndicatorTimeframe::class.java)
            if (rawIntraday5m.isNotEmpty()) pMap[PriceIndicatorTimeframe.M5] = rawIntraday5m
            if (liveDailyCandles.isNotEmpty()) pMap[PriceIndicatorTimeframe.D1] = liveDailyCandles
            priceCandlesMap = pMap

            val cMap = EnumMap<ChartTimeframe, List<OhlcCandle>>(ChartTimeframe::class.java)
            if (rawIntraday5m.isNotEmpty()) {
                cMap[ChartTimeframe.M5] = rawIntraday5m.takeLast(80)
                cMap[ChartTimeframe.M15] = TechnicalIndicators.resampleIntradayCandles(rawIntraday5m.takeLast(320), 900L).takeLast(80)
                cMap[ChartTimeframe.M30] = TechnicalIndicators.resampleIntradayCandles(rawIntraday5m.takeLast(600), 1800L).takeLast(80)
                cMap[ChartTimeframe.H1] = TechnicalIndicators.resampleIntradayCandles(rawIntraday5m, 3600L).takeLast(80)
            }
            if (liveDailyCandles.isNotEmpty()) {
                cMap[ChartTimeframe.D1] = liveDailyCandles.takeLast(80)
                cMap[ChartTimeframe.W1] = TechnicalIndicators.resampleWeeklyCandles(liveDailyCandles.takeLast(450)).takeLast(80)
            }
            candlesMap = cMap

            candles = mainCandles.ifEmpty { cMap[ChartTimeframe.M5] ?: cMap[ChartTimeframe.D1].orEmpty() }

            if (hasMainCandles) {
                technicals = TechnicalIndicators.compute(
                    candles = candles,
                    lastPrice = lastPrice,
                    dayHigh = dayHigh,
                    dayLow = dayLow,
                    previousClose = previousClose,
                    volumeVsWeekAvgPercent = volumeVsWeekAvgPct
                )
                val tMap = EnumMap<ChartTimeframe, TechnicalSummary>(ChartTimeframe::class.java)
                val maMap = EnumMap<ChartTimeframe, Long>(ChartTimeframe::class.java)
                for ((tf, tfBars) in cMap) {
                    val tfPrevClose = if (tfBars.size >= 2) tfBars[tfBars.size - 2].close else previousClose
                    tMap[tf] = TechnicalIndicators.compute(
                        candles = tfBars,
                        lastPrice = lastPrice,
                        dayHigh = if (tf.isIntraday) dayHigh else tfBars.last().high,
                        dayLow = if (tf.isIntraday) dayLow else tfBars.last().low,
                        previousClose = if (tf.isIntraday) previousClose else tfPrevClose,
                        volumeVsWeekAvgPercent = volumeVsWeekAvgPct
                    )
                    maMap[tf] = TechnicalIndicators.computeMaBitmaskFromCandles(tfBars, lastPrice)
                }
                technicalsMap = tMap
                maSignalsMap = maMap
            } else {
                // Scanner-populated stock with hydrated real Yahoo OHLC candles: preserve TradingView scanner signals
                technicalsMap = TechnicalIndicators.buildScannerTechnicalSummaries(
                    rec1m = recAll1m,
                    rec5m = recAll5m,
                    rec15m = recAll15m,
                    rec30m = recAll30m,
                    rec1h = recAll1h,
                    recDaily = recAllDaily,
                    rec1w = recAll1w,
                    lastPrice = lastPrice,
                    dayHigh = dayHigh,
                    dayLow = dayLow,
                    previousClose = previousClose,
                    volumeVsWeekAvgPercent = volumeVsWeekAvgPct,
                    rsi14 = rsi14,
                    macdLine = macdLine,
                    macdSignal = macdSignal,
                    vwap = vwap,
                    ema20 = ema20,
                    ema50 = ema50
                )
                val maMap = EnumMap<ChartTimeframe, Long>(ChartTimeframe::class.java)
                maMap[ChartTimeframe.M5] = maBits5m
                maMap[ChartTimeframe.M15] = maBits15m
                maMap[ChartTimeframe.M30] = maBits30m
                maMap[ChartTimeframe.H1] = maBits1h
                maMap[ChartTimeframe.D1] = maBitsD1
                maMap[ChartTimeframe.W1] = maBitsW1
                maSignalsMap = maMap
                val activeTf = runCatching { ChartTimeframe.valueOf(activeTimeframeName) }
                    .getOrDefault(ChartTimeframe.M5)
                technicals = technicalsMap[activeTf]
                    ?: technicalsMap[ChartTimeframe.D1]
                    ?: technicalsMap.values.firstOrNull()
                    ?: TechnicalIndicators.compute(
                        candles = emptyList(),
                        lastPrice = lastPrice,
                        dayHigh = dayHigh,
                        dayLow = dayLow,
                        previousClose = previousClose,
                        volumeVsWeekAvgPercent = volumeVsWeekAvgPct
                    )
            }
        } else {
            candles = emptyList()
            candlesMap = emptyMap()
            priceCandlesMap = emptyMap()
            oneDayAgoVol = oneDayAgoVolume.takeIf { it > 0L } ?: weekAvgVolume
            dailyWeekAvgVol = dailyWeekAvgVolume.takeIf { it > 0L } ?: weekAvgVolume
            fifteenDayAvgVol = fifteenDayAvgVolume.takeIf { it > 0L } ?: dailyWeekAvgVol
            oneMonthAvgVol = oneMonthAvgVolume.takeIf { it > 0L } ?: fifteenDayAvgVol

            technicalsMap = TechnicalIndicators.buildScannerTechnicalSummaries(
                rec1m = recAll1m,
                rec5m = recAll5m,
                rec15m = recAll15m,
                rec30m = recAll30m,
                rec1h = recAll1h,
                recDaily = recAllDaily,
                rec1w = recAll1w,
                lastPrice = lastPrice,
                dayHigh = dayHigh,
                dayLow = dayLow,
                previousClose = previousClose,
                volumeVsWeekAvgPercent = volumeVsWeekAvgPct,
                rsi14 = rsi14,
                macdLine = macdLine,
                macdSignal = macdSignal,
                vwap = vwap,
                ema20 = ema20,
                ema50 = ema50
            )
            val maMap = EnumMap<ChartTimeframe, Long>(ChartTimeframe::class.java)
            maMap[ChartTimeframe.M5] = maBits5m
            maMap[ChartTimeframe.M15] = maBits15m
            maMap[ChartTimeframe.M30] = maBits30m
            maMap[ChartTimeframe.H1] = maBits1h
            maMap[ChartTimeframe.D1] = maBitsD1
            maMap[ChartTimeframe.W1] = maBitsW1
            maSignalsMap = maMap
            val activeTf = runCatching { ChartTimeframe.valueOf(activeTimeframeName) }
                .getOrDefault(ChartTimeframe.M5)
            technicals = technicalsMap[activeTf]
                ?: technicalsMap[ChartTimeframe.D1]
                ?: technicalsMap.values.firstOrNull()
                ?: TechnicalIndicators.compute(
                    candles = emptyList(),
                    lastPrice = lastPrice,
                    dayHigh = dayHigh,
                    dayLow = dayLow,
                    previousClose = previousClose,
                    volumeVsWeekAvgPercent = volumeVsWeekAvgPct
                )
        }

        val fundamentalSummary = FundamentalScorer.evaluate(meta.fundamentals)
        val change = lastPrice - previousClose
        val changePercent = if (previousClose != 0.0) (change / previousClose) * 100.0 else 0.0
        val baseReturnSummary = ReturnScoreCalculator.evaluate(
            return1D = changePercent,
            return1W = perf1wPct,
            return1M = perf1mPct,
            return3M = perf3mPct,
            return6M = perf6mPct,
            return1Y = perf1yPct,
            return5Y = perf5yPct
        )
        val dailyCandlesForReturn = priceCandlesMap[PriceIndicatorTimeframe.D1]
            ?: candlesMap[ChartTimeframe.D1]
            ?: emptyList()
        val returnSummary = if (
            dailyCandlesForReturn.size >= 2 &&
            (baseReturnSummary.return1W == null || baseReturnSummary.return1M == null || baseReturnSummary.return1Y == null)
        ) {
            ReturnScoreCalculator.mergeWithDailyCandles(
                existing = baseReturnSummary,
                dailyCandles = dailyCandlesForReturn,
                currentPrice = lastPrice,
                dayChangePercent = changePercent
            )
        } else {
            baseReturnSummary
        }

        return IntradayStock(
            metadata = meta,
            lastPrice = lastPrice,
            previousClose = previousClose,
            openPrice = openPrice,
            dayHigh = dayHigh,
            dayLow = dayLow,
            week52High = effective52WHigh,
            week52Low = effective52WLow,
            volume = volume,
            weekAvgVolume = weekAvgVolume,
            volumeVsWeekAvgPercent = volumeVsWeekAvgPct,
            downFrom52WHighPercent = downFrom52WHighPct,
            upFrom52WLowPercent = upFrom52WLowPct,
            change = change,
            changePercent = changePercent,
            candles = candles,
            technicals = technicals,
            fundamentalSummary = fundamentalSummary,
            lastUpdatedMillis = lastUpdatedMillis,
            isFromCache = isFromCache,
            oneDayAgoVolume = oneDayAgoVol,
            dailyWeekAvgVolume = dailyWeekAvgVol,
            fifteenDayAvgVolume = fifteenDayAvgVol,
            oneMonthAvgVolume = oneMonthAvgVol,
            candlesByTimeframe = candlesMap,
            technicalsByTimeframe = technicalsMap,
            maSignalsByTimeframe = maSignalsMap,
            candlesByPriceTimeframe = priceCandlesMap,
            returnSummary = returnSummary
        )
    }

    private fun List<Any?>.str(index: Int): String? = getOrNull(index) as? String

    private fun List<Any?>.num(index: Int): Double? = (getOrNull(index) as? Number)?.toDouble()

    private fun normalizeSector(raw: String?): String = when (raw?.trim()) {
        null, "" -> "Others"
        "Technology Services", "Electronic Technology" -> "IT"
        "Finance" -> "Finance"
        "Health Technology", "Health Services" -> "Pharma"
        "Energy Minerals", "Utilities" -> "Energy"
        "Retail Trade" -> "Retail"
        "Consumer Non-Durables" -> "FMCG"
        "Consumer Durables", "Consumer Services" -> "Consumer"
        "Transportation" -> "Transport"
        "Communications" -> "Telecom"
        "Non-Energy Minerals", "Process Industries" -> "Materials"
        "Producer Manufacturing" -> "Mfg"
        "Industrial Services" -> "Industrials"
        "Commercial Services", "Distribution Services" -> "Services"
        else -> raw.trim().substringBefore(' ').take(12)
    }

    private companion object {
        const val FULL_SCAN_INTERVAL_MS = 5L * 60L * 1000L
        const val PORTFOLIO_FAST_OPEN_TTL_MS = 3_500L
        const val PORTFOLIO_FAST_CLOSED_TTL_MS = 25_000L
        const val COLD_FIRST_PAGE_SIZE = 800
        const val WARM_FIRST_PAGE_SIZE = 3200
        const val FULL_SCAN_CHUNK_SIZE = 3200
        const val PRIORITY_TOP_LIMIT = 400
        // Default NSE/BSE scan universe: Market Cap > ₹1,000 Cr and < ₹2,50,000 Cr (₹2.5 Lakh Cr)
        const val DEFAULT_SCAN_MIN_MARKET_CAP_INR = 10_000_000_000.0
        const val DEFAULT_SCAN_MAX_MARKET_CAP_INR = 2_500_000_000_000.0
    }
}
