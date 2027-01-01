package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.local.CachedChartCandlesEntity
import com.example.data.local.CachedScreenerResultEntity
import com.example.data.local.CachedWatchlistEntity
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.MarketDatabase
import com.example.data.local.OfflineCacheDao
import com.example.data.local.SerializableCandle
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.remote.CandleMergeUtil
import com.example.data.remote.ChartResult
import com.example.data.remote.DataFreshnessPolicy
import com.example.data.remote.DataTier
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
import com.example.domain.indicator.FundamentalScoreEngine
import com.example.domain.indicator.MovingAverageBitmask
import com.example.domain.indicator.MultiTimeframeTechnicalCalculator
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.HttpException
import java.text.SimpleDateFormat
import java.util.EnumMap
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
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
        val domain: IntradayStock,
        val beta: Double? = null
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
    private val candles1mCache = ConcurrentHashMap<String, Pair<Long, List<OhlcCandle>>>()
    private val session5mFetchedDateBySymbol = ConcurrentHashMap<String, String>()
    private val resolvedYahooSymbolCache = ConcurrentHashMap<String, String>()

    private data class IndexFeedMeta(
        val isDelayed: Boolean,
        val delayMinutes: Int,
        val dataSource: String
    )
    private data class RealTimeEquityQuote(
        val lastPrice: Double,
        val previousClose: Double,
        val openPrice: Double,
        val dayHigh: Double,
        val dayLow: Double,
        val volume: Long,
        val week52High: Double?,
        val week52Low: Double?,
        val vwap: Double?,
        val fetchedAtMillis: Long,
        val source: String,
        val exchangeTimestampMillis: Long = 0L
    )
    private val indexFeedMetaBySymbol = ConcurrentHashMap<String, IndexFeedMeta>()
    private val realTimeQuotesBySymbol = ConcurrentHashMap<String, RealTimeEquityQuote>()
    private val fastSymbolCache = ConcurrentHashMap<String, Pair<Long, IntradayStock>>()
    private val inFlightFastSymbols = ConcurrentHashMap<String, CompletableDeferred<List<IntradayStock>>>()
    private val inFlightSingleQuotes = ConcurrentHashMap<String, CompletableDeferred<RealTimeEquityQuote?>>()
    private val inFlightFastLanePolls = ConcurrentHashMap<String, CompletableDeferred<List<IntradayStock>>>()
    private val inFlightSearchQueries = ConcurrentHashMap<String, CompletableDeferred<List<IntradayStock>>>()
    private val searchQueryCache = ConcurrentHashMap<String, Pair<Long, List<IntradayStock>>>()
    private val searchResolvedEntitiesBySymbol = ConcurrentHashMap<String, StockSnapshotEntity>()
    private val promotedFastLaneBySymbol = ConcurrentHashMap<String, Long>()
    private val verifiedQuotePollMillisBySymbol = ConcurrentHashMap<String, Long>()
    private val _verifiedQuoteTickFlow = MutableStateFlow(0L)
    val verifiedQuoteTickFlow: Flow<Long> = _verifiedQuoteTickFlow.asStateFlow()
    private val activeOpenChartSymbol = AtomicReference<String?>(null)
    private val refreshMutex = Mutex()
    private val realTimeOverlayMutex = Mutex()
    private val fastLaneMutex = Mutex()
    private val entitiesBySymbolCache = ConcurrentHashMap<String, StockSnapshotEntity>()
    @Volatile
    private var entitiesCacheHydrated: Boolean = false
    @Volatile
    private var lastFullScanMillis: Long = 0L
    @Volatile
    private var lastFullScanAttemptMillis: Long = 0L
    @Volatile
    private var lastYahooFallbackMillis: Long = 0L
    @Volatile
    private var lastIndicesRefreshMillis: Long = 0L
    @Volatile
    private var lastNseBulkFetchMillis: Long = 0L
    @Volatile
    private var scannerRateLimitUntilMillis: Long = 0L
    @Volatile
    private var workingFullScanTierIndex: Int = 0
    @Volatile
    private var lastUniverseHash: String = ""
    @Volatile
    private var lastUniverseVersion: Int = SCREENER_UNIVERSE_VERSION
    @Volatile
    private var nseSessionCookieFetchedMillis: Long = 0L
    @Volatile
    private var yahooCrumbValue: String = ""
    @Volatile
    private var yahooCrumbFetchedMillis: Long = 0L
    @Volatile
    private var hasRecoveredCandleBlobs: Boolean = false
    @Volatile
    private var screenerTabVisible: Boolean = true

    fun setScreenerTabVisible(visible: Boolean) {
        screenerTabVisible = visible
    }

    fun isScreenerTabVisible(): Boolean = screenerTabVisible

    fun hasCachedUniverse(): Boolean = entitiesBySymbolCache.isNotEmpty()

    fun getSnapshotDao(): StockSnapshotDao = dao

    fun getOfflineCacheDao(): OfflineCacheDao? = offlineCacheDao

    /**
     * Patches the in-memory `entitiesBySymbolCache` and `domainCache` for [symbol] with a valid
     * backfilled `perf3yPct` value so live emissions keep displaying it without overwriting with null.
     */
    fun updateCachedPerf3y(symbol: String, perf3y: Double) {
        if (!perf3y.isFinite()) return
        val clean = symbol.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return
        val base = clean.substringBefore('.')
        val candidateKeys = listOf(clean, "$base.NS", "$base.BO").distinct()
        for (key in candidateKeys) {
            val existing = entitiesBySymbolCache[key] ?: continue
            if (existing.perf3yPct == null) {
                entitiesBySymbolCache[key] = existing.copy(perf3yPct = perf3y)
            }
        }
        synchronized(cacheLock) {
            for (key in candidateKeys) {
                val cached = domainCache[key] ?: continue
                if (cached.entity.perf3yPct == null || cached.domain.returnSummary.return3Y == null) {
                    val updatedEntity = cached.entity.copy(perf3yPct = cached.entity.perf3yPct ?: perf3y)
                    val updatedDomain = cached.domain.copy(
                        returnSummary = cached.domain.returnSummary.copy(
                            return3Y = cached.domain.returnSummary.return3Y ?: perf3y
                        )
                    )
                    domainCache[key] = cached.copy(entity = updatedEntity, domain = updatedDomain)
                }
            }
        }
    }

    suspend fun persistBackfilledPerf3y(symbol: String, perf3y: Double) {
        if (!perf3y.isFinite()) return
        val clean = symbol.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return
        updateCachedPerf3y(clean, perf3y)
        runCatching { dao.updatePerf3y(clean, perf3y) }
    }

    fun getVerifiedQuoteTimestamp(symbol: String): Long {
        val clean = symbol.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return 0L
        val base = clean.substringBefore('.')
        return maxOf(
            verifiedQuotePollMillisBySymbol[clean] ?: 0L,
            verifiedQuotePollMillisBySymbol["$base.NS"] ?: 0L,
            verifiedQuotePollMillisBySymbol["$base.BO"] ?: 0L,
            realTimeQuotesBySymbol[clean]?.fetchedAtMillis ?: 0L,
            realTimeQuotesBySymbol["$base.NS"]?.fetchedAtMillis ?: 0L,
            realTimeQuotesBySymbol["$base.BO"]?.fetchedAtMillis ?: 0L
        )
    }

    fun getQuoteExchangeTimestamp(symbol: String): Long {
        val clean = symbol.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return 0L
        val base = clean.substringBefore('.')
        return maxOf(
            realTimeQuotesBySymbol[clean]?.exchangeTimestampMillis ?: 0L,
            realTimeQuotesBySymbol["$base.NS"]?.exchangeTimestampMillis ?: 0L,
            realTimeQuotesBySymbol["$base.BO"]?.exchangeTimestampMillis ?: 0L
        )
    }

    fun getLatestExchangeTimestampMillis(): Long {
        var latest = 0L
        for (q in realTimeQuotesBySymbol.values) {
            if (q.exchangeTimestampMillis > latest) latest = q.exchangeTimestampMillis
        }
        return latest
    }

    fun getLatestFetchedAtMillis(): Long {
        var latest = 0L
        for (ts in verifiedQuotePollMillisBySymbol.values) {
            if (ts > latest) latest = ts
        }
        for (q in realTimeQuotesBySymbol.values) {
            if (q.fetchedAtMillis > latest) latest = q.fetchedAtMillis
        }
        return latest
    }

    private fun recordVerifiedQuoteTimestamp(symbol: String, timestampMillis: Long) {
        verifiedQuotePollMillisBySymbol[symbol.uppercase(Locale.US)] = timestampMillis
    }

    private val sharedLiveStocks: Flow<List<IntradayStock>> = dao.observeAllStocks()
        .map { entities ->
            if (entities.isNotEmpty()) {
                val map = HashMap<String, StockSnapshotEntity>(entities.size * 2)
                for (entity in entities) {
                    map[entity.symbol] = entity
                }
                entitiesBySymbolCache.clear()
                entitiesBySymbolCache.putAll(map)
                entitiesCacheHydrated = true
            }
            buildDomainList(entities, isFromCache = false)
        }
        .flowOn(Dispatchers.Default)
        .catch { err ->
            Log.w("MarketRepository", "observeAllStocks stream failed: ${err.message}")
            if (!hasRecoveredCandleBlobs) {
                hasRecoveredCandleBlobs = true
                repoScope.launch(Dispatchers.IO) {
                    runCatching { dao.clearAllCandleBlobs() }
                }
            }
            emit(emptyList())
        }
        .shareIn(
            scope = repoScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L, replayExpirationMillis = 0L),
            replay = 1
        )

    private suspend fun loadExistingBySymbol(): Map<String, StockSnapshotEntity> {
        if (entitiesCacheHydrated && entitiesBySymbolCache.isNotEmpty()) {
            return HashMap(entitiesBySymbolCache)
        }
        val rows = try {
            dao.getAllStocksOnce()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // Recover automatically if SQLite CursorWindow overflowed due to oversized candle blobs
            Log.w("MarketRepository", "Room getAllStocksOnce failed (${t.message}); pruning oversized candle blobs")
            runCatching { dao.clearAllCandleBlobs() }
            runCatching { dao.getAllStocksOnce() }.getOrDefault(emptyList())
        }
        if (rows.isNotEmpty()) {
            val map = HashMap<String, StockSnapshotEntity>(rows.size * 2)
            for (entity in rows) {
                map[entity.symbol] = entity
            }
            entitiesBySymbolCache.clear()
            entitiesBySymbolCache.putAll(map)
            entitiesCacheHydrated = true
            return map
        }
        entitiesCacheHydrated = true
        return emptyMap()
    }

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
                val currentBeta = MultiTimeframeTechnicalCalculator.getCachedBeta(entity.symbol)
                if (cached != null && cached.isFromCache == isFromCache && cached.entity == entity && cached.beta == currentBeta) {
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
                    domainCache[entity.symbol] = CachedDomainEntry(entity, isFromCache, built, built.technicals.beta)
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
        result.sortWith(compareByDescending<IntradayStock> { it.metadata.marketCapCr }.thenBy { it.metadata.symbol })
        val universeHash = computeUniverseHash(result)
        if (universeHash.isNotEmpty() && universeHash != lastUniverseHash) {
            if (lastUniverseHash.isNotEmpty()) {
                android.util.Log.d(
                    "MarketRepository",
                    "Screener universe v$SCREENER_UNIVERSE_VERSION hash updated: $lastUniverseHash -> $universeHash"
                )
            }
            lastUniverseHash = universeHash
            lastUniverseVersion = SCREENER_UNIVERSE_VERSION
        }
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

    /**
     * Reads the FULL cached stock universe directly from Room (`stock_snapshots`),
     * bypassing any UI search filters, pagination, or `activeSymbols` subset.
     */
    suspend fun getFullUniverseSnapshot(): List<IntradayStock> {
        val entities = withContext(Dispatchers.IO) {
            try {
                dao.getAllStocksOnce()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w("MarketRepository", "getFullUniverseSnapshot failed (${t.message}); pruning oversized candle blobs")
                runCatching { dao.clearAllCandleBlobs() }
                runCatching { dao.getAllStocksOnce() }.getOrDefault(emptyList())
            }
        }
        if (entities.isEmpty()) return emptyList()
        return withContext(Dispatchers.Default) {
            buildDomainList(entities, isFromCache = false)
        }
    }

    fun observeStock(symbol: String, isOfflineSnapshot: Boolean = false): Flow<IntradayStock?> {
        val snapshotFlow = dao.observeStock(symbol).map { entity ->
            if (entity == null) return@map null
            val cached = synchronized(cacheLock) { domainCache[entity.symbol] }
            val currentBeta = MultiTimeframeTechnicalCalculator.getCachedBeta(entity.symbol)
            if (cached != null && cached.isFromCache == isOfflineSnapshot && cached.entity == entity && cached.beta == currentBeta) {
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
                    domainCache[entity.symbol] = CachedDomainEntry(entity, isOfflineSnapshot, built, built.technicals.beta)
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
        refreshMutex.withLock {
            val semaphore = Semaphore(6)
            val now = System.currentTimeMillis()
            val existingBySymbol = loadExistingBySymbol()

            // Explicit manual refresh / Retry clears rate-limit cooldown so live fetch runs immediately
            if (!liveQuoteOnly) {
                scannerRateLimitUntilMillis = 0L
                lastFullScanAttemptMillis = 0L
            }

            // Avoid duplicating global/scan index requests every 3s when ScreenerViewModel's dedicated
            // index poller already refreshed indices within the last 4.5 seconds.
            val shouldRefreshIndicesHere = !liveQuoteOnly || (now - lastIndicesRefreshMillis) >= 4_500L
            val indicesDeferred = if (shouldRefreshIndicesHere) {
                async {
                    val indexEntities = fetchRealTimeIndices(semaphore = semaphore, now = now)
                    if (indexEntities.isNotEmpty()) {
                        runCatching { dao.upsertIndices(indexEntities) }
                    }
                    indexEntities
                }
            } else null

            // TradingView's public india/scan delays NSE/BSE stock quotes by 15 minutes (`delayed_streaming_900`).
            // Always run our genuine 0-delay NSE India live feed in parallel with TradingView so
            // screener stocks receive authentic real-time prices, %Chg, High/Low, and Volume.
            val nseBulkDeferred = if (existingBySymbol.isNotEmpty()) {
                async {
                    fetchDirectNseLiveQuotesIfDue(
                        existingBySymbol = existingBySymbol,
                        timeframe = timeframe,
                        nowMillis = now,
                        force = !liveQuoteOnly
                    )
                }
            } else null

            val effectiveFullScanIntervalMs = if (
                screenerTabVisible && com.example.util.MarketHoursUtil.isIndianMarketOpen(now)
            ) {
                FULL_SCAN_VISIBLE_OPEN_INTERVAL_MS
            } else {
                FULL_SCAN_INTERVAL_MS
            }
            val fullScanToleranceMs = (effectiveFullScanIntervalMs - 5_000L).coerceAtLeast(15_000L)
            val fullScanFresh = lastFullScanMillis > 0L && (now - lastFullScanMillis) < fullScanToleranceMs
            val fullScanCoolingDown = lastFullScanAttemptMillis > 0L &&
                (now - lastFullScanAttemptMillis) < FULL_SCAN_RETRY_COOLDOWN_MS
            val scannerRateLimited = now < scannerRateLimitUntilMillis
            val canUseFastLiveQuotes = liveQuoteOnly &&
                existingBySymbol.isNotEmpty() &&
                (fullScanFresh || priorityQuoteOnly || fullScanCoolingDown || scannerRateLimited)

            if (canUseFastLiveQuotes) {
                // Strict source separation: live Tier 1/2 quotes come EXCLUSIVELY from non-TradingView
                // sources (NSE Direct batch + Yahoo Finance v7 + per-symbol live quote cascade).
                // Never overwrite live UI prices with 15-minute-delayed TradingView /india/scan data.
                val nseBulkMap = nseBulkDeferred?.await().orEmpty()

                val workingMap = HashMap<String, StockSnapshotEntity>(existingBySymbol.size * 2)
                workingMap.putAll(existingBySymbol)
                val touchedSymbols = HashSet<String>(nseBulkMap.size + prioritySymbols.size + 16)
                for ((sym, rtEntity) in nseBulkMap) {
                    val base = workingMap[sym] ?: rtEntity
                    val rtQuote = realTimeQuotesBySymbol[sym]
                    workingMap[sym] = if (rtQuote != null) {
                        applyRealTimeQuote(base, rtQuote, timeframe)
                    } else {
                        rtEntity
                    }
                    touchedSymbols.add(sym)
                }

                // Overlay genuine 0-delay real-time quotes onto ALL visible screener results +
                // watchlist + portfolio + alert stocks not freshly covered by NSE NIFTY TOTAL MARKET
                // (e.g., mid/small-cap NSE stocks like ALLDIGI/GHCLTEXTIL/SILVERTUC and BSE .BO stocks).
                val priorityRtMap = withTimeoutOrNull(4_500L) {
                    fetchRealTimePriorityQuotes(
                        baseBySymbol = workingMap,
                        prioritySymbols = prioritySymbols,
                        alreadyFreshSymbols = nseBulkMap.keys,
                        timeframe = timeframe,
                        nowMillis = System.currentTimeMillis(),
                        forceRefresh = false,
                        maxTargets = 48
                    )
                }.orEmpty()
                for ((sym, rtEntity) in priorityRtMap) {
                    workingMap[sym] = rtEntity
                    touchedSymbols.add(sym)
                }

                if (touchedSymbols.isNotEmpty()) {
                    val updatedList = touchedSymbols.mapNotNull { workingMap[it] }
                    upsertDifferential(existingBySymbol, updatedList)
                    indicesDeferred?.let { withTimeoutOrNull(5_000L) { it.await() } }
                    return@withLock MarketSyncResult.LiveSuccess
                }

                indicesDeferred?.let { withTimeoutOrNull(5_000L) { it.await() } }
                if (fullScanCoolingDown || System.currentTimeMillis() < scannerRateLimitUntilMillis) {
                    return@withLock MarketSyncResult.PartialOrCached(
                        "Live scanner temporarily busy; retrying shortly."
                    )
                }
            }

            lastFullScanAttemptMillis = now
            val scannedStocks = scanAllNseBseStocks(
                timeframe = timeframe,
                nowMillis = now,
                onFirstPageReady = { firstPage ->
                    if (firstPage.isNotEmpty()) {
                        val protectedFirst = firstPage.map { applyRealTimeProtection(it, now) }
                        if (existingBySymbol.isEmpty()) {
                            protectedFirst.chunked(250).forEach { batch ->
                                runCatching { dao.upsertStocks(batch) }
                            }
                            protectedFirst.forEach { entitiesBySymbolCache[it.symbol] = it }
                            entitiesCacheHydrated = true
                        } else {
                            upsertDifferential(existingBySymbol, protectedFirst)
                        }
                    }
                },
                onChunkReady = { chunk ->
                    if (chunk.isNotEmpty()) {
                        val protectedChunk = chunk.map { applyRealTimeProtection(it, now) }
                        upsertDifferential(existingBySymbol, protectedChunk)
                    }
                }
            )
            indicesDeferred?.let { withTimeoutOrNull(5_000L) { it.await() } }

            if (scannedStocks.isNotEmpty()) {
                lastFullScanMillis = now
                // Retain OHLC candle blobs only for the top 60 most recently hydrated stocks (<24h & compact)
                // so stock_snapshots never overflows SQLite CursorWindow or triggers OOM crashes.
                val candleRetainCutOff = now - CANDLE_RETENTION_MAX_AGE_MS
                val candleKeepSymbols = existingBySymbol.values.asSequence()
                    .filter { existing ->
                        val totalLen = existing.candlesJson.length +
                            existing.intradayCandlesJson.length +
                            existing.dailyCandlesJson.length
                        totalLen > 12 &&
                            totalLen <= MAX_RETAINED_CANDLE_BYTES &&
                            existing.dailySyncedMillis >= candleRetainCutOff &&
                            !existing.intradayCandlesJson.trimStart().startsWith("[{\"") &&
                            !existing.dailyCandlesJson.trimStart().startsWith("[{\"")
                    }
                    .sortedByDescending { it.dailySyncedMillis }
                    .take(MAX_RETAINED_CANDLE_STOCKS)
                    .mapTo(HashSet(MAX_RETAINED_CANDLE_STOCKS * 2)) { it.symbol }

                val mergedMap = HashMap<String, StockSnapshotEntity>(scannedStocks.size * 2)
                for (fresh in scannedStocks) {
                    val existing = existingBySymbol[fresh.symbol]
                    val combined = if (existing != null) {
                        val keepCandles = fresh.symbol in candleKeepSymbols
                        val carryMaBits = fresh.maBitsD1 == 0L && existing.maBitsD1 != 0L
                        val carryExtFunds = fresh.salesTtmGrowthPct == null && existing.salesTtmGrowthPct != null
                        // Strict source separation: TradingView full scan refreshes ONLY fundamentals,
                        // static metadata, returns, and indicator snapshots. Never overwrite existing
                        // live LTP / Day% / OHLC / Volume / VWAP with 15-min-delayed TradingView values.
                        val preserveLivePrice = existing.lastPrice > 0.0 && existing.lastPrice.isFinite()
                        val keptPrice = if (preserveLivePrice) existing.lastPrice else fresh.lastPrice
                        val keptPrevClose = if (preserveLivePrice && existing.previousClose > 0.0) existing.previousClose else fresh.previousClose
                        val keptOpen = if (preserveLivePrice && existing.openPrice > 0.0) existing.openPrice else fresh.openPrice
                        val keptHigh = if (preserveLivePrice && existing.dayHigh > 0.0) existing.dayHigh else fresh.dayHigh
                        val keptLow = if (preserveLivePrice && existing.dayLow > 0.0) existing.dayLow else fresh.dayLow
                        val keptVol = if (preserveLivePrice && existing.volume > 0L) existing.volume else fresh.volume
                        val keptVwap = if (preserveLivePrice && existing.vwap > 0.0) existing.vwap else fresh.vwap
                        val keptW52High = if (preserveLivePrice) max(existing.week52High, fresh.week52High) else fresh.week52High
                        val keptW52Low = if (preserveLivePrice && existing.week52Low > 0.0) min(existing.week52Low, fresh.week52Low.takeIf { it > 0.0 } ?: existing.week52Low) else fresh.week52Low
                        val recomputedPe = if (preserveLivePrice) {
                            CandleMergeUtil.computeLocalPe(keptPrice, fresh.eps ?: existing.eps, fresh.peRatio)
                        } else {
                            fresh.peRatio
                        }
                        val recomputedMcapCr = if (preserveLivePrice) {
                            CandleMergeUtil.computeLocalMarketCapCr(
                                price = keptPrice,
                                sharesOutstanding = fresh.sharesOutstanding ?: existing.sharesOutstanding,
                                fallbackMarketCapCr = fresh.marketCapCr.takeIf { it > 0L } ?: existing.marketCapCr
                            )
                        } else {
                            fresh.marketCapCr
                        }
                        fresh.copy(
                            lastPrice = keptPrice,
                            previousClose = keptPrevClose,
                            openPrice = keptOpen,
                            dayHigh = keptHigh,
                            dayLow = keptLow,
                            week52High = keptW52High,
                            week52Low = keptW52Low,
                            volume = keptVol,
                            vwap = keptVwap,
                            peRatio = recomputedPe,
                            marketCapCr = recomputedMcapCr,
                            lastUpdatedMillis = if (preserveLivePrice) max(existing.lastUpdatedMillis, now) else now,
                            candlesJson = if (keepCandles) existing.candlesJson else "[]",
                            intradayCandlesJson = if (keepCandles) existing.intradayCandlesJson else "[]",
                            dailyCandlesJson = if (keepCandles) existing.dailyCandlesJson else "[]",
                            dailySyncedMillis = if (keepCandles) existing.dailySyncedMillis else 0L,
                            maBitsD1 = if (carryMaBits) existing.maBitsD1 else fresh.maBitsD1,
                            maBits5m = if (carryMaBits) existing.maBits5m else fresh.maBits5m,
                            maBits15m = if (carryMaBits) existing.maBits15m else fresh.maBits15m,
                            maBits30m = if (carryMaBits) existing.maBits30m else fresh.maBits30m,
                            maBits1h = if (carryMaBits) existing.maBits1h else fresh.maBits1h,
                            maBitsW1 = if (carryMaBits) existing.maBitsW1 else fresh.maBitsW1,
                            salesQoqGrowthPct = if (carryExtFunds) existing.salesQoqGrowthPct else (fresh.salesQoqGrowthPct ?: existing.salesQoqGrowthPct),
                            salesQoqYoyGrowthPct = if (carryExtFunds) existing.salesQoqYoyGrowthPct else (fresh.salesQoqYoyGrowthPct ?: existing.salesQoqYoyGrowthPct),
                            salesTtmGrowthPct = if (carryExtFunds) existing.salesTtmGrowthPct else (fresh.salesTtmGrowthPct ?: existing.salesTtmGrowthPct),
                            salesYoyGrowthPct = if (carryExtFunds) existing.salesYoyGrowthPct else (fresh.salesYoyGrowthPct ?: existing.salesYoyGrowthPct),
                            profitQoqGrowthPct = if (carryExtFunds) existing.profitQoqGrowthPct else (fresh.profitQoqGrowthPct ?: existing.profitQoqGrowthPct),
                            profitQoqYoyGrowthPct = if (carryExtFunds) existing.profitQoqYoyGrowthPct else (fresh.profitQoqYoyGrowthPct ?: existing.profitQoqYoyGrowthPct),
                            profitTtmGrowthPct = if (carryExtFunds) existing.profitTtmGrowthPct else (fresh.profitTtmGrowthPct ?: existing.profitTtmGrowthPct),
                            profitYoyGrowthPct = if (carryExtFunds) existing.profitYoyGrowthPct else (fresh.profitYoyGrowthPct ?: existing.profitYoyGrowthPct),
                            epsQoqGrowthPct = if (carryExtFunds) existing.epsQoqGrowthPct else (fresh.epsQoqGrowthPct ?: existing.epsQoqGrowthPct),
                            epsQoqYoyGrowthPct = if (carryExtFunds) existing.epsQoqYoyGrowthPct else (fresh.epsQoqYoyGrowthPct ?: existing.epsQoqYoyGrowthPct),
                            epsTtmGrowthPct = if (carryExtFunds) existing.epsTtmGrowthPct else (fresh.epsTtmGrowthPct ?: existing.epsTtmGrowthPct),
                            epsYoyGrowthPct = if (carryExtFunds) existing.epsYoyGrowthPct else (fresh.epsYoyGrowthPct ?: existing.epsYoyGrowthPct),
                            ebitdaQoqGrowthPct = if (carryExtFunds) existing.ebitdaQoqGrowthPct else (fresh.ebitdaQoqGrowthPct ?: existing.ebitdaQoqGrowthPct),
                            ebitdaQoqYoyGrowthPct = if (carryExtFunds) existing.ebitdaQoqYoyGrowthPct else (fresh.ebitdaQoqYoyGrowthPct ?: existing.ebitdaQoqYoyGrowthPct),
                            ebitdaTtmGrowthPct = if (carryExtFunds) existing.ebitdaTtmGrowthPct else (fresh.ebitdaTtmGrowthPct ?: existing.ebitdaTtmGrowthPct),
                            ebitdaYoyGrowthPct = if (carryExtFunds) existing.ebitdaYoyGrowthPct else (fresh.ebitdaYoyGrowthPct ?: existing.ebitdaYoyGrowthPct),
                            roicPct = fresh.roicPct ?: existing.roicPct,
                            debtToEquity = fresh.debtToEquity ?: existing.debtToEquity,
                            operatingMarginPct = fresh.operatingMarginPct ?: existing.operatingMarginPct,
                            netMarginPct = fresh.netMarginPct ?: existing.netMarginPct,
                            ebitdaMarginPct = fresh.ebitdaMarginPct ?: existing.ebitdaMarginPct,
                            perf1wPct = fresh.perf1wPct ?: existing.perf1wPct,
                            perf1mPct = fresh.perf1mPct ?: existing.perf1mPct,
                            perf3mPct = fresh.perf3mPct ?: existing.perf3mPct,
                            perf6mPct = fresh.perf6mPct ?: existing.perf6mPct,
                            perf1yPct = fresh.perf1yPct ?: existing.perf1yPct,
                            perf3yPct = fresh.perf3yPct ?: existing.perf3yPct,
                            perf5yPct = fresh.perf5yPct ?: existing.perf5yPct
                        )
                    } else {
                        fresh
                    }
                    mergedMap[combined.symbol] = applyRealTimeProtection(combined, now)
                }

                // Overlay genuine 0-delay real-time NSE bulk quotes + priority visible screener quotes
                // directly onto the freshly scanned universe so prices are real-time immediately.
                val nseBulkMap = nseBulkDeferred?.await()
                    ?: fetchDirectNseLiveQuotesIfDue(
                        existingBySymbol = mergedMap,
                        timeframe = timeframe,
                        nowMillis = System.currentTimeMillis(),
                        force = true
                    )
                for ((sym, _) in nseBulkMap) {
                    val base = mergedMap[sym] ?: continue
                    val rtQuote = realTimeQuotesBySymbol[sym] ?: continue
                    mergedMap[sym] = applyRealTimeQuote(base, rtQuote, timeframe)
                }
                val priorityRtMap = withTimeoutOrNull(4_500L) {
                    fetchRealTimePriorityQuotes(
                        baseBySymbol = mergedMap,
                        prioritySymbols = prioritySymbols,
                        alreadyFreshSymbols = nseBulkMap.keys,
                        timeframe = timeframe,
                        nowMillis = System.currentTimeMillis(),
                        forceRefresh = !liveQuoteOnly,
                        maxTargets = 48
                    )
                }.orEmpty()
                for ((sym, rtEntity) in priorityRtMap) {
                    mergedMap[sym] = rtEntity
                }

                if (searchResolvedEntitiesBySymbol.isNotEmpty()) {
                    for ((sym, resolvedEntity) in searchResolvedEntitiesBySymbol) {
                        if (sym !in mergedMap) {
                            mergedMap[sym] = applyRealTimeProtection(resolvedEntity, now)
                        } else {
                            val current = mergedMap.getValue(sym)
                            if (current.marketCapCr <= 0L && resolvedEntity.marketCapCr > 0L) {
                                mergedMap[sym] = current.copy(marketCapCr = resolvedEntity.marketCapCr)
                            }
                        }
                    }
                }
                if (prioritySymbols.isNotEmpty() && existingBySymbol.isNotEmpty()) {
                    for (rawSym in prioritySymbols) {
                        val sym = rawSym.trim().uppercase(Locale.US)
                        if (sym.isEmpty()) continue
                        val base = sym.substringBefore('.')
                        val candidate = existingBySymbol[sym]
                            ?: existingBySymbol["$base.NS"]
                            ?: existingBySymbol["$base.BO"]
                            ?: continue
                        if (candidate.symbol !in mergedMap) {
                            mergedMap[candidate.symbol] = applyRealTimeProtection(candidate, now)
                        }
                    }
                }

                val mergedStocks = mergedMap.values.toList()
                val freshKeys = mergedMap.keys
                val hasStaleSymbols = existingBySymbol.keys.any { it !in freshKeys }
                if (hasStaleSymbols) {
                    runCatching { dao.replaceAllStocks(mergedStocks) }
                        .onFailure { err ->
                            Log.w("MarketRepository", "replaceAllStocks failed: ${err.message}")
                            mergedStocks.chunked(250).forEach { batch -> runCatching { dao.upsertStocks(batch) } }
                        }
                    entitiesBySymbolCache.clear()
                    mergedStocks.forEach { entitiesBySymbolCache[it.symbol] = it }
                    entitiesCacheHydrated = true
                } else {
                    upsertDifferential(existingBySymbol, mergedStocks)
                }
                return@withLock MarketSyncResult.LiveSuccess
            }

            // If full fundamental scan failed but we have cached universe rows, refresh live prices
            // STRICTLY from non-TradingView sources (NSE Direct batch + Yahoo Finance v7 + per-symbol).
            if (existingBySymbol.isNotEmpty()) {
                val nseBulkMap = nseBulkDeferred?.await().orEmpty()
                val workingMap = HashMap<String, StockSnapshotEntity>(existingBySymbol.size * 2)
                workingMap.putAll(existingBySymbol)
                val touched = HashSet<String>(nseBulkMap.size + prioritySymbols.size + 16)
                for ((sym, rtEntity) in nseBulkMap) {
                    val base = workingMap[sym] ?: rtEntity
                    val rtQuote = realTimeQuotesBySymbol[sym]
                    workingMap[sym] = if (rtQuote != null) applyRealTimeQuote(base, rtQuote, timeframe) else rtEntity
                    touched.add(sym)
                }
                val priorityRtMap = withTimeoutOrNull(5_000L) {
                    fetchRealTimePriorityQuotes(
                        baseBySymbol = workingMap,
                        prioritySymbols = prioritySymbols,
                        alreadyFreshSymbols = nseBulkMap.keys,
                        timeframe = timeframe,
                        nowMillis = System.currentTimeMillis(),
                        forceRefresh = true,
                        maxTargets = 48
                    )
                }.orEmpty()
                for ((sym, rtEntity) in priorityRtMap) {
                    workingMap[sym] = rtEntity
                    touched.add(sym)
                }
                if (touched.isNotEmpty()) {
                    upsertDifferential(existingBySymbol, touched.mapNotNull { workingMap[it] })
                    return@withLock MarketSyncResult.LiveSuccess
                }
            }

            // Rate-limit Yahoo fallback so slow/offline mobile networks don't spawn 72 requests every 3 seconds
            if (lastYahooFallbackMillis > 0L && (now - lastYahooFallbackMillis) < YAHOO_FALLBACK_COOLDOWN_MS) {
                return@withLock if (existingBySymbol.isNotEmpty()) {
                    MarketSyncResult.PartialOrCached(
                        "Full NSE/BSE scanner unreachable; showing latest cached quotes."
                    )
                } else {
                    MarketSyncResult.Error(
                        "Unable to reach live NSE/BSE feed. Showing cached data if available."
                    )
                }
            }

            lastYahooFallbackMillis = now
            // Fallback to curated NSE Yahoo feed if the bulk NSE+BSE scanner cannot be reached
            val fallbackLoaded = refreshViaYahooFallback(timeframe, semaphore, now, existingBySymbol)
            when {
                fallbackLoaded > 0 -> MarketSyncResult.PartialOrCached(
                    "Full NSE/BSE scanner unreachable; loaded $fallbackLoaded core NSE stocks."
                )
                else -> MarketSyncResult.Error(
                    "Unable to reach live NSE/BSE feed. Showing cached data if available."
                )
            }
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
                            mergeFastLiveRow(
                                row = row,
                                existingBySymbol = existingBySymbol,
                                timeframe = timeframe,
                                nowMillis = now,
                                preserveExistingTimeframe = true
                            )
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
                            row.toStockSnapshotEntity(timeframe, now, ScannerColumns.all)
                        }
                    }
                }

                val tvEntities = ExchangeDeduplicator.deduplicateEntities(
                    (fastJobs + fullJobs).awaitAll().flatten()
                )
                val baseForOverlay = HashMap<String, StockSnapshotEntity>(existingBySymbol.size + tvEntities.size + 8).apply {
                    putAll(existingBySymbol)
                    tvEntities.forEach { put(it.symbol, it) }
                }
                val requestedKeys = normalizedSymbols.mapNotNull { sym ->
                    val ticker = ExchangeDeduplicator.normalizeTicker(sym, sym)
                    when {
                        sym in baseForOverlay -> sym
                        "$ticker.NS" in baseForOverlay -> "$ticker.NS"
                        "$ticker.BO" in baseForOverlay -> "$ticker.BO"
                        else -> null
                    }
                }.toSet()
                val rtOverlaid = withTimeoutOrNull(4_500L) {
                    fetchRealTimePriorityQuotes(
                        baseBySymbol = baseForOverlay,
                        prioritySymbols = requestedKeys,
                        alreadyFreshSymbols = emptySet(),
                        timeframe = timeframe,
                        nowMillis = System.currentTimeMillis(),
                        forceRefresh = forceRefresh,
                        maxTargets = requestedKeys.size.coerceAtMost(60)
                    )
                }.orEmpty()
                rtOverlaid.forEach { (sym, rtEntity) -> baseForOverlay[sym] = rtEntity }

                val finalSymbols = LinkedHashSet<String>(tvEntities.size + rtOverlaid.size + 8).apply {
                    tvEntities.forEach { add(it.symbol) }
                    rtOverlaid.keys.forEach { add(it) }
                }
                ExchangeDeduplicator.deduplicateEntities(finalSymbols.mapNotNull { baseForOverlay[it] })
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
                        domainCache[entity.symbol] = CachedDomainEntry(entity, false, stock, stock.technicals.beta)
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

    /**
     * Lightweight, non-blocking 0-delay real-time quote refresh for currently visible screener result
     * stocks. Runs independently of TradingView's heavy full-universe scan lock so switching screener
     * tabs or changing filters snaps displayed rows to live NSE/BSE prices immediately.
     */
    suspend fun refreshRealTimeQuotesForSymbols(
        symbols: Set<String>,
        timeframe: ChartTimeframe = ChartTimeframe.M5,
        forceRefresh: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        if (symbols.isEmpty()) return@withContext 0
        realTimeOverlayMutex.withLock {
            val now = System.currentTimeMillis()
            val existingBySymbol = loadExistingBySymbol()
            if (existingBySymbol.isEmpty()) return@withLock 0

            val nseBulkMap = fetchDirectNseLiveQuotesIfDue(
                existingBySymbol = existingBySymbol,
                timeframe = timeframe,
                nowMillis = now,
                force = false
            )
            val workingMap = HashMap<String, StockSnapshotEntity>(existingBySymbol.size * 2)
            workingMap.putAll(existingBySymbol)
            for ((sym, rtEntity) in nseBulkMap) {
                workingMap[sym] = rtEntity
            }
            val priorityRtMap = withTimeoutOrNull(4_500L) {
                fetchRealTimePriorityQuotes(
                    baseBySymbol = workingMap,
                    prioritySymbols = symbols,
                    alreadyFreshSymbols = nseBulkMap.keys,
                    timeframe = timeframe,
                    nowMillis = System.currentTimeMillis(),
                    forceRefresh = forceRefresh,
                    maxTargets = 40
                )
            }.orEmpty()
            for ((sym, rtEntity) in priorityRtMap) {
                workingMap[sym] = rtEntity
            }

            val updatedSymbols = HashSet<String>(nseBulkMap.size + priorityRtMap.size + 8).apply {
                addAll(nseBulkMap.keys)
                addAll(priorityRtMap.keys)
            }
            if (updatedSymbols.isEmpty()) return@withLock 0

            val updatedEntities = updatedSymbols.mapNotNull { workingMap[it] }
            upsertDifferential(existingBySymbol, updatedEntities)
            updatedEntities.size
        }
    }

    /**
     * Resolves and persists newly listed, recently IPO'd, mega-cap, or otherwise unindexed NSE/BSE
     * stocks matching [rawQuery] using TradingView India symbol/text scan (unrestricted by market-cap
     * range filters), Yahoo Finance search + v7 batch quote, and NSE India autocomplete + equity quote.
     *
     * Newly resolved stocks are upserted into Room (`observeStocks()`) and pinned in
     * [searchResolvedEntitiesBySymbol] so background full-universe scans do not drop them.
     */
    suspend fun searchAndResolveStocks(
        rawQuery: String,
        timeframe: ChartTimeframe = ChartTimeframe.M5
    ): List<IntradayStock> = withContext(Dispatchers.IO) {
        val cleanQuery = rawQuery.trim()
            .removePrefix("NSE:")
            .removePrefix("nse:")
            .removePrefix("BSE:")
            .removePrefix("bse:")
            .removeSuffix(".NS")
            .removeSuffix(".ns")
            .removeSuffix(".BO")
            .removeSuffix(".bo")
            .trim()
            .replace(Regex("\\s+"), " ")
        if (cleanQuery.length < 2) return@withContext emptyList()

        val cacheKey = cleanQuery.lowercase(Locale.US)
        val now = System.currentTimeMillis()
        searchQueryCache[cacheKey]?.let { (ts, cached) ->
            if ((now - ts) < SEARCH_QUERY_CACHE_TTL_MS) {
                return@withContext cached
            }
        }

        val deferred = CompletableDeferred<List<IntradayStock>>()
        val existingInFlight = inFlightSearchQueries.putIfAbsent(cacheKey, deferred)
        if (existingInFlight != null) {
            return@withContext runCatching { existingInFlight.await() }.getOrDefault(emptyList())
        }

        try {
            val resolved = searchAndResolveStocksInternal(
                cleanQuery = cleanQuery,
                timeframe = timeframe,
                nowMillis = now
            )
            if (resolved.isNotEmpty()) {
                searchQueryCache[cacheKey] = now to resolved
                if (searchQueryCache.size > 40) {
                    val cutoff = now - SEARCH_QUERY_CACHE_TTL_MS
                    val it = searchQueryCache.entries.iterator()
                    while (it.hasNext() && searchQueryCache.size > 30) {
                        val entry = it.next()
                        if (entry.value.first < cutoff) it.remove()
                    }
                }
            }
            deferred.complete(resolved)
            resolved
        } catch (e: CancellationException) {
            deferred.cancel(e)
            throw e
        } catch (t: Throwable) {
            Log.w("MarketRepository", "searchAndResolveStocks failed for '$cleanQuery': ${t.message}")
            deferred.complete(emptyList())
            emptyList()
        } finally {
            inFlightSearchQueries.remove(cacheKey, deferred)
        }
    }

    private suspend fun searchAndResolveStocksInternal(
        cleanQuery: String,
        timeframe: ChartTimeframe,
        nowMillis: Long
    ): List<IntradayStock> = coroutineScope {
        val existingBySymbol = loadExistingBySymbol()
        val tokenUpper = cleanQuery.uppercase(Locale.US)
        val isSingleToken = !tokenUpper.contains(' ') &&
            tokenUpper.length in 2..20 &&
            tokenUpper.all { it.isLetterOrDigit() || it == '-' || it == '&' }

        // 1A. Direct TradingView ticker lookup (ignores market_cap_basic & type filters)
        val tvDirectDeferred = if (isSingleToken) {
            async {
                withTimeoutOrNull(3_200L) {
                    val tickers = listOf("NSE:$tokenUpper", "BSE:$tokenUpper")
                    executeScannerRequestWithRetry(
                        request = TradingViewScanRequest(
                            filter = emptyList(),
                            symbols = TradingViewSymbols(tickers = tickers),
                            columns = ScannerColumns.all,
                            range = listOf(0, tickers.size)
                        ),
                        label = "searchDirect_$tokenUpper",
                        maxAttempts = 1
                    )?.data?.takeIf { it.isNotEmpty() }
                        ?: executeScannerRequestWithRetry(
                            request = TradingViewScanRequest(
                                filter = emptyList(),
                                symbols = TradingViewSymbols(tickers = tickers),
                                columns = ScannerColumns.baseColumns,
                                range = listOf(0, tickers.size)
                            ),
                            label = "searchDirectBase_$tokenUpper",
                            maxAttempts = 1
                        )?.data.orEmpty()
                }.orEmpty()
            }
        } else null

        // 1B. TradingView description/name text search (unrestricted by market_cap_basic range)
        val tvTextDeferred = async {
            withTimeoutOrNull(3_500L) {
                val exchangeOnlyFilters = listOf(
                    TradingViewFilter(left = "exchange", operation = "in_range", right = listOf("NSE", "BSE")),
                    TradingViewFilter(left = "close", operation = "greater", right = 0)
                )
                val descJob = async {
                    executeScannerRequestWithRetry(
                        request = TradingViewScanRequest(
                            filter = exchangeOnlyFilters + TradingViewFilter(
                                left = "description",
                                operation = "match",
                                right = cleanQuery
                            ),
                            columns = ScannerColumns.baseColumns,
                            range = listOf(0, 30)
                        ),
                        label = "searchDesc",
                        maxAttempts = 1
                    )?.data.orEmpty()
                }
                val nameJob = if (isSingleToken) {
                    async {
                        executeScannerRequestWithRetry(
                            request = TradingViewScanRequest(
                                filter = exchangeOnlyFilters + TradingViewFilter(
                                    left = "name",
                                    operation = "match",
                                    right = tokenUpper
                                ),
                                columns = ScannerColumns.baseColumns,
                                range = listOf(0, 20)
                            ),
                            label = "searchName",
                            maxAttempts = 1
                        )?.data.orEmpty()
                    }
                } else null
                descJob.await() + nameJob?.await().orEmpty()
            }.orEmpty()
        }

        // 2. Yahoo Finance global symbol search filtered to Indian NSE/BSE equities
        val yahooSearchDeferred = async {
            withTimeoutOrNull(3_500L) {
                val resp = runCatching {
                    api.searchSymbols(query = cleanQuery, quotesCount = 15, newsCount = 0)
                }.getOrNull() ?: runCatching {
                    fallbackApi.searchSymbols(query = cleanQuery, quotesCount = 15, newsCount = 0)
                }.getOrNull()
                val hints = LinkedHashMap<String, String>()
                for (q in resp?.quotes.orEmpty()) {
                    val sym = q.symbol?.trim()?.uppercase(Locale.US) ?: continue
                    if (sym.startsWith("^")) continue
                    val qt = q.quoteType?.trim()?.uppercase(Locale.US).orEmpty()
                    if (qt.isNotEmpty() && qt != "EQUITY" && qt != "ETF") continue
                    val canonical = when {
                        sym.endsWith(".NS") || sym.endsWith(".BO") -> sym
                        q.exchange.equals("NSI", ignoreCase = true) ||
                            q.exchange.equals("NSE", ignoreCase = true) -> "${sym.substringBefore('.')}.NS"
                        q.exchange.equals("BOM", ignoreCase = true) ||
                            q.exchange.equals("BSE", ignoreCase = true) -> "${sym.substringBefore('.')}.BO"
                        else -> continue
                    }
                    val label = q.longName?.trim()?.takeIf { it.isNotEmpty() }
                        ?: q.shortName?.trim()?.takeIf { it.isNotEmpty() }
                        ?: ""
                    if (canonical !in hints || label.isNotEmpty()) {
                        hints[canonical] = label
                    }
                }
                hints
            }.orEmpty()
        }

        // 3. NSE India autocomplete search for newly listed NSE equities
        val nseSearchDeferred = async {
            withTimeoutOrNull(3_500L) {
                fetchNseAutocompleteSuggestions(cleanQuery, nowMillis)
            }.orEmpty()
        }

        val tvRows = tvDirectDeferred?.await().orEmpty() + tvTextDeferred.await()
        val tvEntities = tvRows.mapNotNull { row ->
            val colsForRow = if (row.d != null && row.d.size == ScannerColumns.all.size) {
                ScannerColumns.all
            } else {
                ScannerColumns.baseColumns
            }
            row.toStockSnapshotEntity(timeframe, nowMillis, colsForRow)
        }
        val yahooHints = yahooSearchDeferred.await()
        val nseHints = nseSearchDeferred.await()

        val nameHints = LinkedHashMap<String, String>(yahooHints.size + nseHints.size + 4).apply {
            putAll(yahooHints)
            nseHints.forEach { (sym, name) ->
                if (sym !in this || this[sym].isNullOrBlank()) put(sym, name)
            }
        }

        val resolvedBySymbol = LinkedHashMap<String, StockSnapshotEntity>(tvEntities.size + nameHints.size + 4)
        for (entity in tvEntities) {
            val prev = resolvedBySymbol[entity.symbol]
            if (prev == null || (prev.marketCapCr <= 0L && entity.marketCapCr > 0L)) {
                resolvedBySymbol[entity.symbol] = entity
            }
        }

        // Any discovered symbols missing from TradingView (or lacking NSE/BSE metadata)
        val discoveredSymbols = LinkedHashSet<String>(nameHints.keys.size + 2).apply {
            addAll(nameHints.keys)
            if (isSingleToken && resolvedBySymbol.isEmpty()) {
                add("$tokenUpper.NS")
                add("$tokenUpper.BO")
            }
        }
        val missingFromTv = discoveredSymbols.asSequence()
            .filter {
                it !in resolvedBySymbol &&
                    (it !in existingBySymbol || (existingBySymbol[it]?.marketCapCr ?: 0L) <= 0L)
            }
            .sortedBy { if (it.endsWith(".NS")) 0 else 1 }
            .take(16)
            .toList()

        if (missingFromTv.isNotEmpty()) {
            val tvBatchTickers = missingFromTv.mapNotNull(::toTradingViewTicker).distinct()
            if (tvBatchTickers.isNotEmpty() && System.currentTimeMillis() >= scannerRateLimitUntilMillis) {
                val extraTvRows = withTimeoutOrNull(3_500L) {
                    executeScannerRequestWithRetry(
                        request = TradingViewScanRequest(
                            filter = emptyList(),
                            symbols = TradingViewSymbols(tickers = tvBatchTickers),
                            columns = ScannerColumns.all,
                            range = listOf(0, tvBatchTickers.size)
                        ),
                        label = "searchTvBatch",
                        maxAttempts = 1
                    )?.data?.takeIf { it.isNotEmpty() }
                        ?: executeScannerRequestWithRetry(
                            request = TradingViewScanRequest(
                                filter = emptyList(),
                                symbols = TradingViewSymbols(tickers = tvBatchTickers),
                                columns = ScannerColumns.baseColumns,
                                range = listOf(0, tvBatchTickers.size)
                            ),
                            label = "searchTvBatchBase",
                            maxAttempts = 1
                        )?.data.orEmpty()
                }.orEmpty()
                for (row in extraTvRows) {
                    val colsForRow = if (row.d != null && row.d.size == ScannerColumns.all.size) {
                        ScannerColumns.all
                    } else {
                        ScannerColumns.baseColumns
                    }
                    val entity = row.toStockSnapshotEntity(timeframe, nowMillis, colsForRow) ?: continue
                    resolvedBySymbol[entity.symbol] = entity
                }
            }
        }

        // Resolve remaining missing symbols (e.g., brand-new IPOs) or backfill 0 marketCapCr via Yahoo v7 + NSE quote-equity
        val stillMissingSymbols = discoveredSymbols.asSequence()
            .filter {
                it !in resolvedBySymbol &&
                    (it !in existingBySymbol || (existingBySymbol[it]?.marketCapCr ?: 0L) <= 0L)
            }
            .take(12)
            .toSet()
        val zeroMcapSymbols = resolvedBySymbol.values.asSequence()
            .filter { it.marketCapCr <= 0L }
            .map { it.symbol }
            .take(12)
            .toSet()
        val quoteNeedSymbols = stillMissingSymbols + zeroMcapSymbols

        if (quoteNeedSymbols.isNotEmpty()) {
            val v7Entities = withTimeoutOrNull(3_500L) {
                fetchYahooV7SearchEntities(
                    symbols = quoteNeedSymbols,
                    nameHints = nameHints,
                    timeframe = timeframe,
                    nowMillis = nowMillis
                )
            }.orEmpty()
            for ((sym, entity) in v7Entities) {
                val existingTv = resolvedBySymbol[sym]
                if (existingTv == null) {
                    resolvedBySymbol[sym] = entity
                } else if (existingTv.marketCapCr <= 0L && entity.marketCapCr > 0L) {
                    resolvedBySymbol[sym] = existingTv.copy(
                        marketCapCr = entity.marketCapCr,
                        companyName = existingTv.companyName.ifBlank { entity.companyName }
                    )
                }
            }

            // NSE quote-equity fallback for newly listed NSE stocks still missing quote or marketCapCr
            val nseFallbackTargets = quoteNeedSymbols.asSequence()
                .filter { sym ->
                    sym.endsWith(".NS") &&
                        (sym !in resolvedBySymbol || (resolvedBySymbol[sym]?.marketCapCr ?: 0L) <= 0L)
                }
                .take(4)
                .toList()
            if (nseFallbackTargets.isNotEmpty()) {
                val nseEntities = nseFallbackTargets.map { sym ->
                    async {
                        withTimeoutOrNull(3_000L) {
                            fetchNseQuoteSearchEntity(
                                symbol = sym,
                                companyNameHint = nameHints[sym],
                                timeframe = timeframe,
                                nowMillis = nowMillis
                            )
                        }
                    }
                }.awaitAll().filterNotNull()
                for (nseEntity in nseEntities) {
                    val prev = resolvedBySymbol[nseEntity.symbol]
                    if (prev == null) {
                        resolvedBySymbol[nseEntity.symbol] = nseEntity
                    } else if (prev.marketCapCr <= 0L && nseEntity.marketCapCr > 0L) {
                        resolvedBySymbol[nseEntity.symbol] = prev.copy(
                            marketCapCr = nseEntity.marketCapCr,
                            lastPrice = if (nseEntity.lastPrice > 0.0) nseEntity.lastPrice else prev.lastPrice,
                            previousClose = if (nseEntity.previousClose > 0.0) nseEntity.previousClose else prev.previousClose,
                            sector = if (prev.sector == "Others" && nseEntity.sector != "Others") nseEntity.sector else prev.sector,
                            companyName = if (prev.companyName == prev.ticker && nseEntity.companyName.isNotBlank()) nseEntity.companyName else prev.companyName
                        )
                    }
                }
            }

            // Final Yahoo chart fallback for top Yahoo/NSE suggestions still without quotes
            val chartFallbackTargets = stillMissingSymbols.asSequence()
                .filter { it !in resolvedBySymbol }
                .take(3)
                .toList()
            if (chartFallbackTargets.isNotEmpty()) {
                val chartEntities = chartFallbackTargets.map { sym ->
                    async {
                        withTimeoutOrNull(2_500L) {
                            val chart = fetchChartWithFallback(
                                symbol = sym,
                                interval = "1d",
                                range = "5d",
                                cacheBuster = nowMillis
                            ) ?: return@withTimeoutOrNull null
                            val ticker = sym.substringBefore('.')
                            val exchange = if (sym.endsWith(".BO")) "BSE" else "NSE"
                            val spec = StockMetadata(
                                symbol = sym,
                                ticker = ticker,
                                companyName = nameHints[sym]?.takeIf { it.isNotBlank() } ?: ticker,
                                sector = "Others",
                                marketCapCategory = MarketCapCategory.SMALL,
                                marketCapCr = 0L,
                                fundamentals = FundamentalMetrics(0.0, 0.0, 0.0, 0.0, 22.0, 14.0),
                                exchange = exchange
                            )
                            parseStockEntityForTimeframe(
                                metaSpec = spec,
                                result = chart,
                                timeframe = timeframe,
                                nowMillis = nowMillis
                            )
                        }
                    }
                }.awaitAll().filterNotNull()
                for (entity in chartEntities) {
                    resolvedBySymbol[entity.symbol] = entity
                }
            }
        }

        if (resolvedBySymbol.isEmpty()) return@coroutineScope emptyList()

        // Preserve any already-cached candles/fundamentals when merging with existing Room records
        val mergedEntities = HashMap<String, StockSnapshotEntity>(resolvedBySymbol.size * 2)
        for ((sym, fresh) in resolvedBySymbol) {
            val existing = existingBySymbol[sym]
            mergedEntities[sym] = if (existing != null) {
                fresh.copy(
                    candlesJson = existing.candlesJson.takeIf { it.length > 4 } ?: fresh.candlesJson,
                    intradayCandlesJson = existing.intradayCandlesJson.takeIf { it.length > 4 } ?: fresh.intradayCandlesJson,
                    dailyCandlesJson = existing.dailyCandlesJson.takeIf { it.length > 4 } ?: fresh.dailyCandlesJson,
                    dailySyncedMillis = max(existing.dailySyncedMillis, fresh.dailySyncedMillis),
                    marketCapCr = if (fresh.marketCapCr > 0L) fresh.marketCapCr else existing.marketCapCr
                )
            } else {
                fresh
            }
        }

        // Overlay 0-delay real-time quotes on top of newly discovered entries
        val rtOverlay = withTimeoutOrNull(2_800L) {
            fetchRealTimePriorityQuotes(
                baseBySymbol = mergedEntities,
                prioritySymbols = mergedEntities.keys,
                alreadyFreshSymbols = emptySet(),
                timeframe = timeframe,
                nowMillis = System.currentTimeMillis(),
                forceRefresh = false,
                maxTargets = 16
            )
        }.orEmpty()
        rtOverlay.forEach { (sym, rtEntity) -> mergedEntities[sym] = rtEntity }

        val deduped = ExchangeDeduplicator.deduplicateEntities(mergedEntities.values)
        if (deduped.isNotEmpty()) {
            for (entity in deduped) {
                searchResolvedEntitiesBySymbol[entity.symbol] = entity
            }
            if (searchResolvedEntitiesBySymbol.size > 150) {
                val oldestKeys = searchResolvedEntitiesBySymbol.entries
                    .sortedBy { it.value.lastUpdatedMillis }
                    .take(searchResolvedEntitiesBySymbol.size - 120)
                    .map { it.key }
                oldestKeys.forEach { searchResolvedEntitiesBySymbol.remove(it) }
            }
            upsertDifferential(existingBySymbol, deduped)
            promoteToFastLane(deduped.asSequence().take(10).map { it.symbol }.toList())
        }

        val domains = deduped.map { entity ->
            val domain = entity.toDomain(resolveMetadata(entity), isFromCache = false)
            fastSymbolCache[entity.symbol.uppercase(Locale.US)] = nowMillis to domain
            domain
        }
        com.example.domain.indicator.MarginScoreCalculator.enrichStocksWithMarginScores(domains)
    }

    private fun fetchNseAutocompleteSuggestions(
        cleanQuery: String,
        nowMillis: Long
    ): Map<String, String> {
        if (!ensureNseCookieSession(nowMillis)) return emptyMap()
        val client = NetworkModule.sharedHttpClient
        return runCatching {
            val encoded = java.net.URLEncoder.encode(cleanQuery, "UTF-8")
            val req = Request.Builder()
                .url("https://www.nseindia.com/api/search/autocomplete?q=$encoded")
                .header("Accept", "application/json, text/plain, */*")
                .header("Referer", "https://www.nseindia.com/")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    NetworkModule.clearSessionCookiesForHost("nseindia.com")
                    nseSessionCookieFetchedMillis = 0L
                    return@runCatching emptyMap<String, String>()
                }
                if (!resp.isSuccessful) return@runCatching emptyMap<String, String>()
                val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching emptyMap<String, String>()
                val arr = JSONObject(body).optJSONArray("symbols") ?: return@runCatching emptyMap<String, String>()
                val out = LinkedHashMap<String, String>(arr.length() * 2)
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val resultType = item.optString("result_type").trim().lowercase(Locale.US)
                    if (resultType.isNotEmpty() && resultType != "symbol") continue
                    val resultSubType = item.optString("result_sub_type").trim().lowercase(Locale.US)
                    if (resultSubType.isNotEmpty() && resultSubType != "equity" && resultSubType != "sme") continue
                    val sym = item.optString("symbol").trim().uppercase(Locale.US)
                    if (sym.isEmpty() || sym.contains(' ')) continue
                    val info = item.optString("symbol_info").trim()
                    out["$sym.NS"] = info
                    if (out.size >= 12) break
                }
                out
            }
        }.getOrDefault(emptyMap())
    }

    private fun fetchYahooV7SearchEntities(
        symbols: Set<String>,
        nameHints: Map<String, String>,
        timeframe: ChartTimeframe,
        nowMillis: Long
    ): Map<String, StockSnapshotEntity> {
        if (symbols.isEmpty()) return emptyMap()
        val targets = symbols.asSequence()
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.endsWith(".NS") || it.endsWith(".BO") }
            .distinct()
            .take(20)
            .toList()
        if (targets.isEmpty()) return emptyMap()

        val client = NetworkModule.sharedHttpClient
        val encoded = java.net.URLEncoder.encode(targets.joinToString(","), "UTF-8")
        val fields = "symbol,shortName,longName,regularMarketPrice,regularMarketChange,regularMarketChangePercent,regularMarketPreviousClose,regularMarketDayHigh,regularMarketDayLow,regularMarketVolume,marketCap,fiftyTwoWeekHigh,fiftyTwoWeekLow"
        val crumb = ensureYahooCrumb(nowMillis)
        val crumbParam = if (crumb.isNotBlank()) "&crumb=${java.net.URLEncoder.encode(crumb, "UTF-8")}" else ""

        val hosts = listOf("query1.finance.yahoo.com", "query2.finance.yahoo.com")
        for (host in hosts) {
            val url = "https://$host/v7/finance/quote?symbols=$encoded&fields=$fields$crumbParam"
            val parsed = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json, text/plain, */*")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        yahooCrumbValue = ""
                        yahooCrumbFetchedMillis = 0L
                        NetworkModule.clearSessionCookiesForHost("yahoo.com")
                        return@runCatching emptyMap<String, StockSnapshotEntity>()
                    }
                    if (!resp.isSuccessful) return@runCatching emptyMap<String, StockSnapshotEntity>()
                    val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching emptyMap<String, StockSnapshotEntity>()
                    val results = JSONObject(body)
                        .optJSONObject("quoteResponse")
                        ?.optJSONArray("result")
                        ?: return@runCatching emptyMap<String, StockSnapshotEntity>()
                    val out = LinkedHashMap<String, StockSnapshotEntity>(results.length() * 2)
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val sym = item.optString("symbol").trim().uppercase(Locale.US)
                        if (sym.isEmpty()) continue
                        val ltp = item.optDouble("regularMarketPrice", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 } ?: continue
                        val metaChange = item.optDouble("regularMarketChange", Double.NaN).takeIf { it.isFinite() }
                        val rawPrev = item.optDouble("regularMarketPreviousClose", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 }
                        val prevClose = when {
                            rawPrev != null -> rawPrev
                            metaChange != null && (ltp - metaChange) > 0.0 -> ltp - metaChange
                            else -> ltp
                        }
                        val high = item.optDouble("regularMarketDayHigh", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 } ?: max(ltp, prevClose)
                        val low = item.optDouble("regularMarketDayLow", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 } ?: min(ltp, prevClose)
                        val w52High = item.optDouble("fiftyTwoWeekHigh", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 } ?: max(high, ltp)
                        val w52Low = item.optDouble("fiftyTwoWeekLow", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 } ?: min(low, ltp)
                        val vol = item.optLong("regularMarketVolume", 0L).coerceAtLeast(0L)
                        val rawMcapInr = item.optDouble("marketCap", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 }
                        val mcapCr = rawMcapInr?.let { (it / 10_000_000.0).roundToLong().coerceAtLeast(0L) } ?: 0L
                        val ticker = sym.substringBefore('.')
                        val companyName = item.optString("longName").trim().takeIf { it.isNotEmpty() }
                            ?: item.optString("shortName").trim().takeIf { it.isNotEmpty() }
                            ?: nameHints[sym]?.takeIf { it.isNotBlank() }
                            ?: ticker
                        val exchange = if (sym.endsWith(".BO")) "BSE" else "NSE"
                        out[sym] = StockSnapshotEntity(
                            symbol = sym,
                            lastPrice = ltp,
                            previousClose = prevClose,
                            openPrice = prevClose,
                            dayHigh = max(high, ltp),
                            dayLow = min(low, ltp).coerceAtLeast(0.01),
                            week52High = max(w52High, max(high, ltp)),
                            week52Low = min(w52Low, min(low, ltp)).coerceAtLeast(0.01),
                            volume = vol,
                            weekAvgVolume = vol.coerceAtLeast(1L),
                            candlesJson = "[]",
                            lastUpdatedMillis = nowMillis,
                            ticker = ticker,
                            companyName = companyName,
                            exchange = exchange,
                            sector = "Others",
                            marketCapCr = mcapCr,
                            vwap = (max(high, ltp) + min(low, ltp).coerceAtLeast(0.01) + ltp) / 3.0,
                            ema20 = ltp,
                            ema50 = ltp,
                            activeTimeframeName = timeframe.name
                        )
                    }
                    out
                }
            }.getOrDefault(emptyMap())
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyMap()
    }

    private fun fetchNseQuoteSearchEntity(
        symbol: String,
        companyNameHint: String?,
        timeframe: ChartTimeframe,
        nowMillis: Long
    ): StockSnapshotEntity? {
        if (!ensureNseCookieSession(nowMillis)) return null
        val ticker = symbol.substringBefore('.').trim().uppercase(Locale.US)
        if (ticker.isEmpty()) return null
        val client = NetworkModule.sharedHttpClient
        return runCatching {
            val encoded = java.net.URLEncoder.encode(ticker, "UTF-8")
            val req = Request.Builder()
                .url("https://www.nseindia.com/api/quote-equity?symbol=$encoded")
                .header("Accept", "application/json, text/plain, */*")
                .header("Referer", "https://www.nseindia.com/get-quotes/equity?symbol=$encoded")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    NetworkModule.clearSessionCookiesForHost("nseindia.com")
                    nseSessionCookieFetchedMillis = 0L
                    return@runCatching null
                }
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching null
                val root = JSONObject(body)
                val priceInfo = root.optJSONObject("priceInfo") ?: return@runCatching null
                val ltp = priceInfo.optDouble("lastPrice", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
                    ?: priceInfo.optDouble("open", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
                    ?: priceInfo.optDouble("basePrice", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
                    ?: return@runCatching null
                val prevClose = priceInfo.optDouble("previousClose", Double.NaN)
                    .takeIf { it.isFinite() && it > 0.0 } ?: ltp
                val open = priceInfo.optDouble("open", Double.NaN)
                    .takeIf { it.isFinite() && it > 0.0 } ?: prevClose
                val intra = priceInfo.optJSONObject("intraDayHighLow")
                val high = intra?.optDouble("max", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                    ?: max(ltp, open)
                val low = intra?.optDouble("min", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                    ?: min(ltp, open)
                val w52 = priceInfo.optJSONObject("weekHighLow")
                val w52High = w52?.optDouble("max", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                    ?: max(high, ltp)
                val w52Low = w52?.optDouble("min", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                    ?: min(low, ltp)
                val vwap = priceInfo.optDouble("vwap", Double.NaN)
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?: ((high + low + ltp) / 3.0)
                val vol = root.optJSONObject("preOpenMarket")?.optLong("totalTradedVolume", 0L)?.coerceAtLeast(0L) ?: 0L
                val issuedSize = root.optJSONObject("securityInfo")?.optDouble("issuedSize", Double.NaN)
                    ?.takeIf { it.isFinite() && it > 0.0 }
                val mcapCr = issuedSize?.let { ((it * ltp) / 10_000_000.0).roundToLong().coerceAtLeast(0L) } ?: 0L
                val info = root.optJSONObject("info")
                val metadataObj = root.optJSONObject("metadata")
                val companyName = info?.optString("companyName")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: companyNameHint?.takeIf { it.isNotBlank() }
                    ?: ticker
                val sector = normalizeSector(
                    metadataObj?.optString("industry")
                        ?: info?.optString("industry")
                )
                StockSnapshotEntity(
                    symbol = "$ticker.NS",
                    lastPrice = ltp,
                    previousClose = prevClose,
                    openPrice = open,
                    dayHigh = max(high, ltp),
                    dayLow = min(low, ltp).coerceAtLeast(0.01),
                    week52High = max(w52High, max(high, ltp)),
                    week52Low = min(w52Low, min(low, ltp)).coerceAtLeast(0.01),
                    volume = vol,
                    weekAvgVolume = vol.coerceAtLeast(1L),
                    candlesJson = "[]",
                    lastUpdatedMillis = nowMillis,
                    ticker = ticker,
                    companyName = companyName,
                    exchange = "NSE",
                    sector = sector,
                    marketCapCr = mcapCr,
                    vwap = vwap,
                    ema20 = ltp,
                    ema50 = ltp,
                    activeTimeframeName = timeframe.name
                )
            }
        }.getOrNull()
    }

    /**
     * Tracks the currently open full-screen Chart symbol so the Fast Lane (1.5–2s) keeps its LTP,
     * `% Change`, and intraday candle tail updated continuously without delay.
     */
    fun setActiveOpenChartSymbol(symbol: String?) {
        val clean = symbol?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
        activeOpenChartSymbol.set(clean)
        if (clean != null) {
            promotedFastLaneBySymbol[clean] = System.currentTimeMillis()
        }
    }

    fun getActiveOpenChartSymbol(): String? = activeOpenChartSymbol.get()

    /**
     * Promotes newly discovered Slow-Lane screener matches or live Chartink symbols into the
     * Fast Lane so they immediately begin receiving 1.5–2s batched real-time updates.
     */
    fun promoteToFastLane(symbols: Collection<String>) {
        if (symbols.isEmpty()) return
        val now = System.currentTimeMillis()
        for (raw in symbols) {
            val clean = raw.trim().uppercase(Locale.US)
            if (clean.isEmpty()) continue
            val normalized = if (clean.contains('.')) clean else "$clean.NS"
            promotedFastLaneBySymbol[normalized] = now
        }
        if (promotedFastLaneBySymbol.size > 80) {
            val cutoff = now - PROMOTED_FAST_LANE_TTL_MS
            val it = promotedFastLaneBySymbol.entries.iterator()
            while (it.hasNext()) {
                if (it.next().value < cutoff) it.remove()
            }
        }
    }

    fun getPromotedFastLaneSymbols(limit: Int = 20): Set<String> {
        if (promotedFastLaneBySymbol.isEmpty()) return emptySet()
        val now = System.currentTimeMillis()
        val cutoff = now - PROMOTED_FAST_LANE_TTL_MS
        val active = ArrayList<Pair<String, Long>>(promotedFastLaneBySymbol.size)
        val it = promotedFastLaneBySymbol.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (entry.value < cutoff) {
                it.remove()
            } else {
                active.add(entry.key to entry.value)
            }
        }
        active.sortByDescending { it.second }
        return active.asSequence().take(limit).map { it.first }.toCollection(LinkedHashSet())
    }

    /**
     * Fast Lane (1.5–2s) low-latency batch ticker poller for active visible symbols only
     * (open Chart symbol, top 25 visible Screener results, newly promoted Slow-Lane matches,
     * Portfolio holdings, and Watchlist items).
     *
     * Free multi-source Fast Lane priority cascade (run exclusively on Dispatchers.IO):
     * 1. NSE Direct Session-Cookie Batch Feed (`NIFTY 500` via shared OkHttpClient + persistent CookieJar)
     * 2. TradingView India Scanner Batch API (`POST https://scanner.tradingview.com/india/scan`)
     * 3. Yahoo Finance v7 Fast Lane Fallback (`v7/finance/quote?symbols=...` + `query2` mirror)
     * Every quote merges per symbol preferring whichever source carries the newest `exchangeTimestampMillis`.
     */
    suspend fun pollFastLaneQuotes(
        visibleSymbols: Set<String>,
        timeframe: ChartTimeframe = ChartTimeframe.M5,
        forceRefresh: Boolean = false
    ): Int = pollFastLaneQuotesBatch(
        visibleSymbols = visibleSymbols,
        timeframe = timeframe,
        forceRefresh = forceRefresh
    ).size

    /**
     * Same Fast Lane batch poller as [pollFastLaneQuotes], returning the exact fresh
     * [IntradayStock] batch so [QuoteHub] can immediately patch the latest intraday candle,
     * recompute `TS` and `VG %` on `Dispatchers.Default`, and emit one atomic update to
     * `QuoteHub.sharedLiveQuotes` on the same frame.
     */
    suspend fun pollFastLaneQuotesBatch(
        visibleSymbols: Set<String>,
        timeframe: ChartTimeframe = ChartTimeframe.M5,
        forceRefresh: Boolean = false
    ): List<IntradayStock> = withContext(Dispatchers.IO) {
        val coalesceKey = buildString(128) {
            append(timeframe.name)
            append('|')
            append(if (forceRefresh) '1' else '0')
            append('|')
            val openChartKey = activeOpenChartSymbol.get()
            if (openChartKey != null) {
                append(openChartKey)
                append(',')
            }
            visibleSymbols.asSequence()
                .map { it.trim().uppercase(Locale.US) }
                .filter { it.isNotEmpty() }
                .sorted()
                .take(FAST_LANE_MAX_SYMBOLS)
                .forEach { sym ->
                    append(sym)
                    append(',')
                }
        }
        val inFlightDeferred = CompletableDeferred<List<IntradayStock>>()
        val existingPoll = inFlightFastLanePolls.putIfAbsent(coalesceKey, inFlightDeferred)
        if (existingPoll != null) {
            return@withContext runCatching { existingPoll.await() }.getOrDefault(emptyList())
        }

        try {
            val missingFromDb = LinkedHashSet<String>()
            val freshDomains = fastLaneMutex.withLock {
                val now = System.currentTimeMillis()
                val existingBySymbol = loadExistingBySymbol()
                if (existingBySymbol.isEmpty()) {
                    if (forceRefresh) {
                        visibleSymbols.forEach { raw ->
                            val clean = raw.trim().uppercase(Locale.US)
                            if (clean.isNotEmpty() && missingFromDb.size < 20) missingFromDb.add(clean)
                        }
                    }
                    return@withLock emptyList()
                }

                val openChart = activeOpenChartSymbol.get()
                val prioritized = LinkedHashSet<String>(128)
                if (openChart != null) prioritized.add(openChart)
                visibleSymbols.forEach { raw ->
                    val clean = raw.trim().uppercase(Locale.US)
                    if (clean.isNotEmpty()) prioritized.add(clean)
                }
                getPromotedFastLaneSymbols(limit = 16).forEach { prioritized.add(it) }

                val resolvedTargets = LinkedHashSet<String>(128)
                for (sym in prioritized) {
                    if (resolvedTargets.size >= FAST_LANE_MAX_SYMBOLS) break
                    val resolved = when {
                        sym in existingBySymbol -> sym
                        !sym.contains('.') && "$sym.NS" in existingBySymbol -> "$sym.NS"
                        !sym.contains('.') && "$sym.BO" in existingBySymbol -> "$sym.BO"
                        else -> {
                            if (forceRefresh && missingFromDb.size < 20) {
                                missingFromDb.add(sym)
                            }
                            continue
                        }
                    }
                    resolvedTargets.add(resolved)
                }
                if (resolvedTargets.isEmpty()) return@withLock emptyList()

                val updatedBySymbol = HashMap<String, StockSnapshotEntity>(resolvedTargets.size * 2)

                // 1. Primary: NSE Direct Session-Cookie Batch Feed (NIFTY 500)
                val bypassCache = forceRefresh || com.example.util.MarketHoursUtil.isIndianMarketOpen(now)
                val nseBatch = fetchDirectNseLiveQuotesIfDue(
                    existingBySymbol = existingBySymbol,
                    timeframe = timeframe,
                    nowMillis = now,
                    force = bypassCache
                )
                for ((sym, rtEntity) in nseBatch) {
                    if (sym !in resolvedTargets) continue
                    val rtQuote = realTimeQuotesBySymbol[sym]
                    recordVerifiedQuoteTimestamp(sym, now)
                    val enriched = if (rtQuote != null) {
                        applyFastLaneQuoteAndCandleTail(
                            entity = existingBySymbol[sym] ?: rtEntity,
                            quote = rtQuote,
                            timeframe = timeframe,
                            preserveExistingTimeframe = false
                        )
                    } else {
                        rtEntity
                    }
                    updatedBySymbol[sym] = enriched
                }

                // 2. Fast Lane Fallback: Yahoo Finance v7 batch (query1/query2 + crumb)
                // Strict source separation: TradingView /india/scan is NEVER polled in the live
                // fast lane because free TradingView NSE quotes are 15 minutes delayed.
                var missingTargets = resolvedTargets.filterTo(LinkedHashSet()) { it !in updatedBySymbol }
                val yahooTargets = resolvedTargets.filterTo(LinkedHashSet()) { sym ->
                    val current = updatedBySymbol[sym]
                    val rt = realTimeQuotesBySymbol[sym]
                    current == null || rt == null || !rt.source.equals("NSE Live Batch", ignoreCase = true)
                }
                if (yahooTargets.isNotEmpty()) {
                    val v7Quotes = fetchYahooV7BatchQuotes(
                        symbols = yahooTargets,
                        existingBySymbol = existingBySymbol,
                        nowMillis = now
                    )
                    for ((sym, quote) in v7Quotes) {
                        val base = existingBySymbol[sym] ?: continue
                        val effectiveQuote = storeRealTimeQuoteIfNewer(sym, quote)
                        recordVerifiedQuoteTimestamp(sym, now)
                        updatedBySymbol[sym] = applyFastLaneQuoteAndCandleTail(
                            entity = base,
                            quote = effectiveQuote,
                            timeframe = timeframe,
                            preserveExistingTimeframe = false
                        )
                        missingTargets.remove(sym)
                    }
                }

                // 3. Per-symbol 0-delay fallback for any still-missing/BSE `.BO` symbol
                missingTargets = resolvedTargets.filterTo(LinkedHashSet()) { it !in updatedBySymbol }
                if (missingTargets.isNotEmpty()) {
                    val perSymbolCap = if (forceRefresh) 16 else 10
                    val perSymbolFallback = withTimeoutOrNull(3_200L) {
                        fetchRealTimePriorityQuotes(
                            baseBySymbol = existingBySymbol,
                            prioritySymbols = missingTargets,
                            alreadyFreshSymbols = updatedBySymbol.keys,
                            timeframe = timeframe,
                            nowMillis = System.currentTimeMillis(),
                            forceRefresh = forceRefresh,
                            maxTargets = missingTargets.size.coerceAtMost(perSymbolCap),
                            skipV7Batch = true
                        )
                    }.orEmpty()
                    for ((sym, rtEntity) in perSymbolFallback) {
                        val rtQuote = realTimeQuotesBySymbol[sym]
                        recordVerifiedQuoteTimestamp(sym, System.currentTimeMillis())
                        updatedBySymbol[sym] = if (rtQuote != null) {
                            applyFastLaneQuoteAndCandleTail(
                                entity = existingBySymbol[sym] ?: rtEntity,
                                quote = rtQuote,
                                timeframe = timeframe,
                                preserveExistingTimeframe = false
                            )
                        } else {
                            rtEntity
                        }
                    }
                }

                if (updatedBySymbol.isEmpty()) return@withLock emptyList()

                val updatedList = updatedBySymbol.values.toList()
                val domains = ArrayList<IntradayStock>(updatedList.size)
                for (entity in updatedList) {
                    val meta = resolveMetadata(entity)
                    val domain = entity.toDomain(meta, isFromCache = false)
                    fastSymbolCache[entity.symbol.uppercase(Locale.US)] = now to domain
                    patchCachedChartsWithLiveQuote(
                        symbol = entity.symbol,
                        livePrice = entity.lastPrice,
                        liveVolume = entity.volume,
                        nowMillis = now
                    )
                    domains.add(domain)
                }
                upsertDifferential(existingBySymbol, updatedList)
                _verifiedQuoteTickFlow.value = now
                domains
            }

            val finalBatch = if (forceRefresh && missingFromDb.isNotEmpty()) {
                val fetchedMissing = runCatching {
                    refreshSymbolsFast(
                        symbols = missingFromDb,
                        timeframe = timeframe,
                        forceRefresh = true
                    )
                }.getOrElse { emptyList() }
                if (fetchedMissing.isEmpty()) freshDomains else (freshDomains + fetchedMissing)
            } else {
                freshDomains
            }
            inFlightDeferred.complete(finalBatch)
            finalBatch
        } catch (e: CancellationException) {
            inFlightDeferred.cancel(e)
            throw e
        } catch (t: Throwable) {
            inFlightDeferred.complete(emptyList())
            emptyList()
        } finally {
            inFlightFastLanePolls.remove(coalesceKey, inFlightDeferred)
        }
    }

    /**
     * Ingests live ticks pushed from Chartink WebView DOM `MutationObserver`
     * (`window.AndroidBridge.onLiveTick(...)`) directly via [MarketDataHub].
     *
     * Runs strictly on [Dispatchers.IO], updates in-memory real-time caches immediately, promotes
     * ticked symbols into the Fast Lane, and persists changed snapshots differentially to Room.
     */
    suspend fun ingestExternalLiveTicks(
        ticks: List<LiveMarketTick>,
        timeframe: ChartTimeframe = ChartTimeframe.M5
    ): Int = withContext(Dispatchers.IO) {
        if (ticks.isEmpty()) return@withContext 0
        val now = System.currentTimeMillis()
        val existingBySymbol = loadExistingBySymbol()
        if (existingBySymbol.isEmpty()) return@withContext 0

        val openChart = activeOpenChartSymbol.get()
        val updatedList = ArrayList<StockSnapshotEntity>(ticks.size)
        val promoted = ArrayList<String>(ticks.size)

        for (tick in ticks) {
            val ltp = tick.lastPrice
            if (!ltp.isFinite() || ltp <= 0.0) continue
            val clean = tick.symbol.trim().uppercase(Locale.US)
            if (clean.isEmpty()) continue
            val resolvedSym = when {
                clean in existingBySymbol -> clean
                !clean.contains('.') && "$clean.NS" in existingBySymbol -> "$clean.NS"
                !clean.contains('.') && "$clean.BO" in existingBySymbol -> "$clean.BO"
                else -> continue
            }
            val existing = existingBySymbol[resolvedSym] ?: continue
            val refPrevClose = existing.previousClose.takeIf { it.isFinite() && it > 0.0 }
                ?: existing.lastPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: 0.0
            if (!isLiveTickPriceSane(
                    tickPrice = ltp,
                    referencePrevClose = refPrevClose,
                    referenceVwap = existing.vwap.takeIf { it.isFinite() && it > 0.0 },
                    changePct = tick.changePercent,
                    symbolForLog = resolvedSym
                )
            ) {
                continue
            }
            val derivedPrevClose = tick.changePercent
                ?.takeIf { it.isFinite() && it > -99.9 }
                ?.let { (ltp / (1.0 + it / 100.0)).coerceAtLeast(0.01) }
            val prevClose = when {
                existing.previousClose > 0.0 && existing.previousClose.isFinite() -> {
                    if (derivedPrevClose != null &&
                        kotlin.math.abs(derivedPrevClose - existing.previousClose) / existing.previousClose <= 0.25
                    ) {
                        derivedPrevClose
                    } else {
                        existing.previousClose
                    }
                }
                derivedPrevClose != null -> derivedPrevClose
                else -> existing.previousClose
            }
            val effVol = tick.volume?.takeIf { it > 0L }?.let { max(it, existing.volume) } ?: existing.volume
            // External DOM ticks (e.g. Chartink) do not carry a guaranteed NSE exchange timestamp;
            // retain 0L when absent rather than fabricating local fetch time as exchange time.
            val exchangeTs = tick.timestampMillis.takeIf { it > 0L } ?: 0L
            val rtQuote = RealTimeEquityQuote(
                lastPrice = ltp,
                previousClose = prevClose,
                openPrice = existing.openPrice,
                dayHigh = max(existing.dayHigh, ltp),
                dayLow = min(existing.dayLow.takeIf { it > 0.0 } ?: ltp, ltp).coerceAtLeast(0.01),
                volume = effVol,
                week52High = max(existing.week52High, ltp),
                week52Low = min(existing.week52Low.takeIf { it > 0.0 } ?: ltp, ltp).coerceAtLeast(0.01),
                vwap = null,
                fetchedAtMillis = now,
                source = tick.source,
                exchangeTimestampMillis = exchangeTs
            )
            val effectiveQuote = storeRealTimeQuoteIfNewer(resolvedSym, rtQuote)
            recordVerifiedQuoteTimestamp(resolvedSym, now)
            promoted.add(resolvedSym)
            val updatedEntity = applyFastLaneQuoteAndCandleTail(
                entity = existing,
                quote = effectiveQuote,
                timeframe = timeframe,
                preserveExistingTimeframe = true
            )
            updatedList.add(updatedEntity)

            val meta = resolveMetadata(updatedEntity)
            val domain = updatedEntity.toDomain(meta, isFromCache = false)
            fastSymbolCache[resolvedSym] = now to domain
            if (openChart != null && resolvedSym.equals(openChart, ignoreCase = true)) {
                patchCachedChartsWithLiveQuote(
                    symbol = resolvedSym,
                    livePrice = ltp,
                    liveVolume = effVol,
                    nowMillis = max(now, exchangeTs)
                )
            }
        }

        if (promoted.isNotEmpty()) {
            promoteToFastLane(promoted)
        }
        if (updatedList.isNotEmpty()) {
            upsertDifferential(existingBySymbol, updatedList)
            _verifiedQuoteTickFlow.value = now
        }
        updatedList.size
    }

    /**
     * Applies a real-time quote AND updates the latest cached intraday candle close/high/low/volume
     * in memory for any open chart or hydrated stock so intraday chart candles tick smoothly in real time.
     */
    private fun applyFastLaneQuoteAndCandleTail(
        entity: StockSnapshotEntity,
        quote: RealTimeEquityQuote,
        timeframe: ChartTimeframe,
        preserveExistingTimeframe: Boolean = false
    ): StockSnapshotEntity {
        val updated = applyRealTimeQuote(
            entity = entity,
            quote = quote,
            timeframe = timeframe,
            preserveExistingTimeframe = preserveExistingTimeframe
        )
        patchCachedChartsWithLiveQuote(
            symbol = entity.symbol,
            livePrice = quote.lastPrice,
            liveVolume = quote.volume,
            nowMillis = quote.fetchedAtMillis
        )
        return updated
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
     * Fetches real-time quotes for all NSE sectoral indices (19) and broad/market-cap/thematic
     * indices (20) in a single batched request from `https://www.nseindia.com/api/allIndices`
     * using the shared [NetworkModule.sharedHttpClient] + persistent CookieJar.
     * Any missing symbol (e.g., BSE `SENSEX` or if NSE rate-limits) falls back cleanly to
     * TradingView Global Scanner and Yahoo Finance (`1m/1d`).
     */
    suspend fun fetchNseSectoralIndices(): Map<String, MarketIndex> = withContext(Dispatchers.IO) {
        data class IndexSpec(
            val displayName: String,
            val nseAliases: List<String>,
            val tvTickers: List<String>,
            val yahooSymbol: String
        )
        val specs = listOf(
            // 19 Sectoral indices (original 12 + 7 added)
            IndexSpec("NIFTY BANK", listOf("NIFTY BANK"), listOf("NSE:BANKNIFTY"), "^NSEBANK"),
            IndexSpec("NIFTY IT", listOf("NIFTY IT"), listOf("NSE:CNXIT"), "^CNXIT"),
            IndexSpec("NIFTY AUTO", listOf("NIFTY AUTO"), listOf("NSE:CNXAUTO"), "^CNXAUTO"),
            IndexSpec("NIFTY FMCG", listOf("NIFTY FMCG"), listOf("NSE:CNXFMCG"), "^CNXFMCG"),
            IndexSpec("NIFTY PHARMA", listOf("NIFTY PHARMA"), listOf("NSE:CNXPHARMA"), "^CNXPHARMA"),
            IndexSpec("NIFTY METAL", listOf("NIFTY METAL"), listOf("NSE:CNXMETAL"), "^CNXMETAL"),
            IndexSpec("NIFTY REALTY", listOf("NIFTY REALTY"), listOf("NSE:CNXREALTY"), "^CNXREALTY"),
            IndexSpec("NIFTY ENERGY", listOf("NIFTY ENERGY"), listOf("NSE:CNXENERGY"), "^CNXENERGY"),
            IndexSpec("NIFTY PSU BANK", listOf("NIFTY PSU BANK"), listOf("NSE:CNXPSUBANK"), "^CNXPSUBANK"),
            IndexSpec("NIFTY FIN SERVICE", listOf("NIFTY FINANCIAL SERVICES", "NIFTY FIN SERVICE"), listOf("NSE:CNXFINANCE", "NSE:FINNIFTY"), "^CNXFIN"),
            IndexSpec("NIFTY MEDIA", listOf("NIFTY MEDIA"), listOf("NSE:CNXMEDIA"), "^CNXMEDIA"),
            IndexSpec("NIFTY OIL & GAS", listOf("NIFTY OIL & GAS"), listOf("NSE:NIFTY_OIL_AND_GAS", "NSE:CNXOILGAS"), "^CNXOILGAS"),
            IndexSpec("NIFTY PRIVATE BANK", listOf("NIFTY PRIVATE BANK", "NIFTY PVT BANK"), listOf("NSE:NIFTY_PVT_BANK", "NSE:NIFTYPVTBANK"), "^NIFTYPVTBANK"),
            IndexSpec("NIFTY HEALTHCARE INDEX", listOf("NIFTY HEALTHCARE INDEX", "NIFTY HEALTHCARE"), listOf("NSE:NIFTY_HEALTHCARE"), "^CNXHEALTHCARE"),
            IndexSpec("NIFTY CONSUMER DURABLES", listOf("NIFTY CONSUMER DURABLES", "NIFTY CONS DURABLES"), listOf("NSE:NIFTY_CONSR_DURBL"), "^CNXCONSRDURBL"),
            IndexSpec("NIFTY INDIA CONSUMPTION", listOf("NIFTY INDIA CONSUMPTION", "NIFTY CONSUMPTION"), listOf("NSE:CNXCONSUMPTION"), "^CNXCONSUM"),
            IndexSpec("NIFTY FINANCIAL SERVICES 25/50", listOf("NIFTY FINANCIAL SERVICES 25/50", "NIFTY FIN SERVICE 25/50", "NIFTY FINSRV25 50"), listOf("NSE:FINNIFTY"), "^CNXFIN"),
            IndexSpec("NIFTY COMMODITIES", listOf("NIFTY COMMODITIES"), listOf("NSE:CNXCOMMODITIES"), "^CNXCMDT"),
            IndexSpec("NIFTY INDIA DEFENCE", listOf("NIFTY INDIA DEFENCE", "NIFTY IND DEFENCE"), listOf("NSE:NIFTY_IND_DEFENCE"), "^CNXDEFENCE"),

            // Benchmark indices
            IndexSpec("NIFTY 50", listOf("NIFTY 50"), listOf("NSE:NIFTY"), "^NSEI"),
            IndexSpec("SENSEX", listOf("SENSEX", "BSE SENSEX"), listOf("BSE:SENSEX"), "^BSESN"),
            IndexSpec("NIFTY NEXT 50", listOf("NIFTY NEXT 50"), listOf("NSE:NIFTYJR"), "^NSMIDCP"),
            IndexSpec("NIFTY 100", listOf("NIFTY 100"), listOf("NSE:CNX100"), "^CNX100"),
            IndexSpec("NIFTY 200", listOf("NIFTY 200"), listOf("NSE:CNX200"), "^CNX200"),
            IndexSpec("NIFTY 500", listOf("NIFTY 500"), listOf("NSE:CNX500"), "^CRSLDX"),
            IndexSpec("INDIA VIX", listOf("INDIA VIX"), listOf("NSE:INDIAVIX"), "^INDIAVIX"),

            // Market Cap indices
            IndexSpec("NIFTY MIDCAP 50", listOf("NIFTY MIDCAP 50"), listOf("NSE:NIFTYMIDCAP50", "NSE:NIFTY_MIDCAP_50"), "^NSEMDCP50"),
            IndexSpec("NIFTY MIDCAP 100", listOf("NIFTY MIDCAP 100", "NIFTY MIDCAP 100 "), listOf("NSE:CNXMIDCAP", "NSE:NIFTY_MIDCAP_100"), "^CNXMIDCAP"),
            IndexSpec("NIFTY MIDCAP 150", listOf("NIFTY MIDCAP 150"), listOf("NSE:NIFTY_MIDCAP_150", "NSE:NIFTYMIDCAP150"), "MID150BEES.NS"),
            IndexSpec("NIFTY SMALLCAP 50", listOf("NIFTY SMALLCAP 50"), listOf("NSE:NIFTY_SMALLCAP_50"), "^CNXSC"),
            IndexSpec("NIFTY SMALLCAP 100", listOf("NIFTY SMALLCAP 100"), listOf("NSE:CNXSMALLCAP", "NSE:NIFTY_SMALLCAP_100"), "^CNXSMALLCAP"),
            IndexSpec("NIFTY SMALLCAP 250", listOf("NIFTY SMALLCAP 250"), listOf("NSE:NIFTY_SMALLCAP_250", "NSE:NIFTYSMALLCAP250"), "^CNXSC"),
            IndexSpec("NIFTY MICROCAP 250", listOf("NIFTY MICROCAP 250"), listOf("NSE:NIFTY_MICROCAP250"), ""),

            // Thematic / Strategy indices
            IndexSpec("NIFTY CPSE", listOf("NIFTY CPSE"), listOf("NSE:NIFTY_CPSE"), "CPSEETF.NS"),
            IndexSpec("NIFTY PSE", listOf("NIFTY PSE"), listOf("NSE:CNXPSE"), "^CNXPSE"),
            IndexSpec("NIFTY MNC", listOf("NIFTY MNC"), listOf("NSE:CNXMNC"), "^CNXMNC"),
            IndexSpec("NIFTY INFRA", listOf("NIFTY INFRASTRUCTURE", "NIFTY INFRA"), listOf("NSE:CNXINFRA"), "^CNXINFRA")
        )

        val now = System.currentTimeMillis()
        val resolved = LinkedHashMap<String, MarketIndex>(specs.size)

        // 1. Primary: Single batched request to NSE India `allIndices` API
        val nseAliasToSpecs = LinkedHashMap<String, MutableList<IndexSpec>>()
        for (spec in specs) {
            for (alias in spec.nseAliases) {
                nseAliasToSpecs.getOrPut(alias.trim().uppercase(Locale.US)) { mutableListOf() }.add(spec)
            }
        }
        withTimeoutOrNull(4_500L) {
            runCatching {
                ensureNseCookieSession(now)
                val req = Request.Builder()
                    .url("https://www.nseindia.com/api/allIndices")
                    .header("Accept", "application/json")
                    .header("Referer", "https://www.nseindia.com/market-data/live-market-indices")
                    .build()
                NetworkModule.sharedHttpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        NetworkModule.clearSessionCookiesForHost("nseindia.com")
                        return@use
                    }
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string() ?: return@use
                    val root = JSONObject(body)
                    val data = root.optJSONArray("data") ?: return@use
                    for (i in 0 until data.length()) {
                        val obj = data.optJSONObject(i) ?: continue
                        val rawIdxName = obj.optString("index").trim().uppercase(Locale.US)
                        val rawIdxSym = obj.optString("indexSymbol").trim().uppercase(Locale.US)
                        val matchedSpecs = nseAliasToSpecs[rawIdxName]
                            ?: nseAliasToSpecs[rawIdxSym]
                            ?: continue
                        val last = obj.optDouble("last", Double.NaN).takeIf { it.isFinite() && it > 0.0 } ?: continue
                        val prevClose = obj.optDouble("previousClose", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 }
                            ?: last
                        val pctRaw = obj.optDouble("percentChange", Double.NaN)
                        val variationRaw = obj.optDouble("variation", Double.NaN)
                        val change = if (variationRaw.isFinite()) variationRaw else (last - prevClose)
                        val pct = when {
                            pctRaw.isFinite() -> pctRaw
                            prevClose > 0.0 -> (change / prevClose) * 100.0
                            else -> 0.0
                        }
                        for (spec in matchedSpecs) {
                            if (spec.displayName in resolved) continue
                            resolved[spec.displayName] = MarketIndex(
                                symbol = spec.yahooSymbol.ifBlank { spec.displayName },
                                displayName = spec.displayName,
                                price = last,
                                previousClose = prevClose,
                                change = change,
                                changePercent = pct,
                                lastUpdatedMillis = now,
                                isDelayed = false,
                                delayMinutes = 0,
                                dataSource = "NSE Live"
                            )
                        }
                    }
                }
            }
        }

        // 2. Fallback: TradingView Global Scanner for any missing symbol (e.g., SENSEX or if NSE rate-limited)
        val missingAfterNse = specs.filter { it.displayName !in resolved }
        if (missingAfterNse.isNotEmpty()) {
            val tickerToSpecs = LinkedHashMap<String, MutableList<IndexSpec>>()
            for (spec in missingAfterNse) {
                for (t in spec.tvTickers) {
                    tickerToSpecs.getOrPut(t) { mutableListOf() }.add(spec)
                }
            }
            if (tickerToSpecs.isNotEmpty()) {
                withTimeoutOrNull(4_500L) {
                    runCatching {
                        val req = TradingViewScanRequest(
                            filter = emptyList(),
                            markets = listOf("global"),
                            symbols = TradingViewSymbols(tickers = tickerToSpecs.keys.toList()),
                            columns = listOf("name", "close", "change", "change_abs", "update_mode"),
                            range = listOf(0, tickerToSpecs.size)
                        )
                        val resp = globalScannerApi.scanGlobalSymbols(req)
                        for (row in resp.data.orEmpty()) {
                            val tvSym = row.s?.trim()?.uppercase() ?: continue
                            val matchedSpecs = tickerToSpecs[tvSym] ?: continue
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
                            for (spec in matchedSpecs) {
                                if (spec.displayName in resolved) continue
                                resolved[spec.displayName] = MarketIndex(
                                    symbol = spec.yahooSymbol.ifBlank { spec.displayName },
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
                }
            }
        }

        // 3. Final fallback: Yahoo Finance chart API for any remaining missing indices
        val missingFinal = specs.filter { it.displayName !in resolved && it.yahooSymbol.isNotBlank() }
        if (missingFinal.isNotEmpty()) {
            val semaphore = Semaphore(4)
            coroutineScope {
                missingFinal.map { spec ->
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
        lastIndicesRefreshMillis = now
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

        // TradingView & Yahoo delay BSE:SENSEX (^BSESN) by 15 minutes; fetch genuine real-time (0m delay)
        // SENSEX in parallel from live Indian market feeds (Moneycontrol -> BSE India -> Groww -> Google Finance).
        val sensexSpec = MarketUniverse.indices[1]
        val liveSensexDeferred = async {
            withTimeoutOrNull(4_000L) {
                fetchRealTimeSensexIndex(sensexSpec = sensexSpec, now = now)
            }
        }

        val resolvedMap = LinkedHashMap<String, IndexSnapshotEntity>(tvDeferred.await())
        val liveSensex = liveSensexDeferred.await()
        if (liveSensex != null) {
            resolvedMap[sensexSpec.symbol] = liveSensex.first
            indexFeedMetaBySymbol[sensexSpec.symbol] = liveSensex.second
        }

        val missingSpecs = MarketUniverse.indices.filter { it.symbol !in resolvedMap }
        if (missingSpecs.isEmpty()) {
            return@coroutineScope MarketUniverse.indices.mapNotNull { resolvedMap[it.symbol] }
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
            resolvedMap[spec.symbol] ?: yahooMap[spec.symbol]
        }
    }

    /**
     * Fetches genuine real-time (0-minute delay) BSE SENSEX quotes from live Indian market feeds
     * because TradingView and Yahoo Finance delay BSE:SENSEX (^BSESN) by 15 minutes.
     */
    private fun fetchRealTimeSensexIndex(
        sensexSpec: MarketUniverse.IndexSpec,
        now: Long
    ): Pair<IndexSnapshotEntity, IndexFeedMeta>? {
        val client = NetworkModule.sharedHttpClient

        fun parseDoubleClean(raw: String?): Double? {
            if (raw.isNullOrBlank()) return null
            return raw.replace(",", "").replace("+", "").replace("%", "").trim()
                .toDoubleOrNull()
                ?.takeIf { it.isFinite() }
        }

        fun buildResult(
            price: Double,
            prevCloseRaw: Double?,
            changeRaw: Double?,
            pctRaw: Double?,
            quoteTimeMillis: Long?,
            source: String
        ): Pair<IndexSnapshotEntity, IndexFeedMeta>? {
            if (!price.isFinite() || price < 10_000.0) return null
            val change = when {
                changeRaw != null && changeRaw.isFinite() -> changeRaw
                prevCloseRaw != null && prevCloseRaw > 0.0 -> price - prevCloseRaw
                pctRaw != null && pctRaw.isFinite() && pctRaw > -99.9 ->
                    price - (price / (1.0 + pctRaw / 100.0))
                else -> 0.0
            }
            val prevClose = when {
                prevCloseRaw != null && prevCloseRaw > 0.0 -> prevCloseRaw
                (price - change) > 0.0 -> price - change
                else -> price
            }
            val pct = when {
                pctRaw != null && pctRaw.isFinite() -> pctRaw
                prevClose > 0.0 -> (change / prevClose) * 100.0
                else -> 0.0
            }
            val effectiveTime = quoteTimeMillis?.takeIf { it > 0L && abs(now - it) < 120_000L } ?: now
            return IndexSnapshotEntity(
                symbol = sensexSpec.symbol,
                displayName = sensexSpec.displayName,
                price = price,
                previousClose = prevClose,
                change = change,
                changePercent = pct,
                lastUpdatedMillis = effectiveTime
            ) to IndexFeedMeta(
                isDelayed = false,
                delayMinutes = 0,
                dataSource = source
            )
        }

        // 1. Moneycontrol Real-Time Index API (0-second delay for BSE SENSEX)
        runCatching {
            val req = Request.Builder()
                .url("https://priceapi.moneycontrol.com/pricefeed/notapplicable/inidicesindia/in%3BSEN")
                .header("Referer", "https://www.moneycontrol.com/")
                .header("Origin", "https://www.moneycontrol.com")
                .header("Accept", "application/json, text/plain, */*")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching null
                val root = JSONObject(body)
                val data = root.optJSONObject("data") ?: return@runCatching null
                val price = parseDoubleClean(data.optString("pricecurrent")) ?: return@runCatching null
                val prevClose = parseDoubleClean(data.optString("priceprevclose"))
                val change = parseDoubleClean(data.optString("pricechange"))
                val pct = parseDoubleClean(data.optString("pricepercentchange"))
                val parsedTs = data.optString("lastupd").takeIf { it.isNotBlank() }?.let { rawTs ->
                    runCatching {
                        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
                            timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
                        }.parse(rawTs.trim())?.time
                    }.getOrNull()
                }
                buildResult(price, prevClose, change, pct, parsedTs, "Moneycontrol Live")
            }
        }.getOrNull()?.let { return it }

        // 2. Official BSE India Real-Time SENSEX API
        runCatching {
            val req = Request.Builder()
                .url("https://api.bseindia.com/BseIndiaAPI/api/GetSensexData/w")
                .header("Referer", "https://www.bseindia.com/")
                .header("Origin", "https://www.bseindia.com")
                .header("Accept", "application/json, text/plain, */*")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string()?.trim()?.takeIf { it.isNotBlank() } ?: return@runCatching null
                val obj = when {
                    body.startsWith("[") -> JSONArray(body).optJSONObject(0)
                    body.startsWith("{") -> JSONObject(body)
                    else -> null
                } ?: return@runCatching null
                val price = parseDoubleClean(obj.optString("ltp").ifBlank { obj.optString("CurrValue") })
                    ?: return@runCatching null
                val change = parseDoubleClean(obj.optString("chg").ifBlank { obj.optString("Chg") })
                val pct = parseDoubleClean(obj.optString("perchg").ifBlank { obj.optString("ChgPer") })
                val prevClose = parseDoubleClean(obj.optString("PrevClose").ifBlank { obj.optString("prevclose") })
                buildResult(price, prevClose, change, pct, now, "BSE India Live")
            }
        }.getOrNull()?.let { return it }

        // 3. Groww Public Real-Time BSE SENSEX API
        runCatching {
            val req = Request.Builder()
                .url("https://groww.in/v1/api/stocks_data/v1/accord_points/exchange/BSE/segment/CASH/latest_indices_ohlc/1")
                .header("Referer", "https://groww.in/")
                .header("Accept", "application/json, text/plain, */*")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching null
                val obj = JSONObject(body)
                val price = obj.optDouble("value", Double.NaN)
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?: obj.optDouble("ltp", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
                    ?: return@runCatching null
                val prevClose = obj.optDouble("close", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
                val change = obj.optDouble("dayChange", Double.NaN).takeIf { it.isFinite() }
                val pct = obj.optDouble("dayChangePerc", Double.NaN).takeIf { it.isFinite() }
                val ts = obj.optLong("tsInMillis", 0L).takeIf { it > 0L }
                buildResult(price, prevClose, change, pct, ts, "Groww Live")
            }
        }.getOrNull()?.let { return it }

        // 4. Google Finance Real-Time BSE SENSEX Quote
        runCatching {
            val req = Request.Builder()
                .url("https://www.google.com/finance/quote/SENSEX:INDEXBOM?hl=en")
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val html = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching null
                val priceMatch = Regex("""data-last-price="([\d.,]+)"""").find(html)
                val prevMatch = Regex("""data-previous-close="([\d.,]+)"""").find(html)
                val price = parseDoubleClean(priceMatch?.groupValues?.getOrNull(1)) ?: return@runCatching null
                val prevClose = parseDoubleClean(prevMatch?.groupValues?.getOrNull(1))
                buildResult(price, prevClose, null, null, now, "Google Finance Live")
            }
        }.getOrNull()?.let { return it }

        return null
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
            toWrite.chunked(250).forEach { batch ->
                runCatching { dao.upsertStocks(batch) }
                    .onFailure { err -> Log.w("MarketRepository", "upsertStocks batch failed: ${err.message}") }
            }
            toWrite.forEach { entitiesBySymbolCache[it.symbol] = it }
            entitiesCacheHydrated = true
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
        // Skip Room writes when price, volume, and structural metrics are unchanged to cut disk IO.
        return false
    }

    private fun defaultUniverseFilters(): List<TradingViewFilter> = listOf(
        TradingViewFilter(left = "type", operation = "in_range", right = listOf("stock")),
        TradingViewFilter(left = "exchange", operation = "in_range", right = listOf("NSE", "BSE")),
        TradingViewFilter(left = "close", operation = "greater", right = 0),
        TradingViewFilter(
            left = "market_cap_basic",
            operation = "in_range",
            right = listOf(DEFAULT_SCAN_MIN_MARKET_CAP_INR, DEFAULT_SCAN_MAX_MARKET_CAP_INR)
        )
    )

    private fun baseUniverseFilters(): List<TradingViewFilter> = listOf(
        TradingViewFilter(left = "type", operation = "in_range", right = listOf("stock")),
        TradingViewFilter(left = "exchange", operation = "in_range", right = listOf("NSE", "BSE")),
        TradingViewFilter(left = "close", operation = "greater", right = 0)
    )

    private fun isInDefaultMarketCapUniverse(marketCapCr: Long): Boolean =
        marketCapCr in DEFAULT_SCAN_MIN_MARKET_CAP_CR..DEFAULT_SCAN_MAX_MARKET_CAP_CR

    private suspend fun executeScannerRequestWithRetry(
        request: TradingViewScanRequest,
        label: String,
        maxAttempts: Int = 2
    ): com.example.data.remote.TradingViewScanResponse? {
        val nowCheck = System.currentTimeMillis()
        if (nowCheck < scannerRateLimitUntilMillis) {
            return null
        }
        for (attempt in 1..maxAttempts) {
            try {
                return scannerApi.scanIndiaStocks(request)
            } catch (e: CancellationException) {
                throw e
            } catch (http: HttpException) {
                val code = http.code()
                Log.w("MarketRepository", "TradingView scan [$label] attempt $attempt HTTP $code: ${http.message()}")
                if (code == 429 || code == 503) {
                    val retryAfterSec = http.response()?.headers()?.get("Retry-After")?.trim()?.toLongOrNull()
                    val backoffMs = ((retryAfterSec ?: 8L) * 1_000L).coerceIn(6_000L, 12_000L)
                    scannerRateLimitUntilMillis = System.currentTimeMillis() + backoffMs
                    return null
                }
                if (code == 400 || code == 422) {
                    // Bad column or filter payload: never retry the exact same payload
                    return null
                }
                if (attempt < maxAttempts) {
                    delay(350L * attempt)
                }
            } catch (t: Throwable) {
                Log.w("MarketRepository", "TradingView scan [$label] attempt $attempt failed: ${t.message}")
                if (attempt < maxAttempts) {
                    delay(350L * attempt)
                }
            }
        }
        return null
    }

    internal suspend fun scanAllNseBseStocks(
        timeframe: ChartTimeframe,
        nowMillis: Long,
        onFirstPageReady: (suspend (List<StockSnapshotEntity>) -> Unit)? = null,
        onChunkReady: (suspend (List<StockSnapshotEntity>) -> Unit)? = null
    ): List<StockSnapshotEntity> {
        val firstPageSize = if (entitiesBySymbolCache.isEmpty()) COLD_FIRST_PAGE_SIZE else WARM_FIRST_PAGE_SIZE
        val pageSize = FULL_SCAN_CHUNK_SIZE
        val maxRowsToScan = 6000

        // Tier 4 once-a-day bulk universe snapshot gate:
        // Never download 144 columns (ScannerColumns.all) repeatedly for list/universe scans.
        // Only run ScannerColumns.all when cache is empty or >24h old; otherwise use LiveFast.
        val allowFullColumnScan = entitiesBySymbolCache.isEmpty() ||
            entitiesBySymbolCache.size < 500 ||
            DataFreshnessPolicy.shouldFetch(
                symbol = DataFreshnessPolicy.UNIVERSE_KEY,
                tier = DataTier.TIER_4_QUARTERLY,
                nowMillis = nowMillis
            )
        if (!allowFullColumnScan && entitiesBySymbolCache.isNotEmpty()) {
            val fastEntities = scanFastLiveQuoteUpdates(
                timeframe = timeframe,
                existingBySymbol = entitiesBySymbolCache,
                nowMillis = nowMillis
            )
            if (fastEntities.isNotEmpty()) {
                return fastEntities
            }
        }

        // Progressive fallback tiers: full columns with server-side MCap range -> reduced columns -> base filters + client MCap filter
        val primaryFilters = defaultUniverseFilters()
        val fallbackFilters = baseUniverseFilters()
        val allTiers: List<Triple<String, List<TradingViewFilter>, List<String>>> = listOf(
            Triple("all+mcapRange", primaryFilters, ScannerColumns.all),
            Triple("extNoOp+mcapRange", primaryFilters, ScannerColumns.coreWithExtendedNoOpIncome),
            Triple("baseExt+mcapRange", primaryFilters, ScannerColumns.coreWithBaseExtended),
            Triple("coreAll+mcapRange", primaryFilters, ScannerColumns.coreAll),
            Triple("baseCols+mcapRange", primaryFilters, ScannerColumns.baseColumns),
            Triple("all+baseFilter", fallbackFilters, ScannerColumns.all),
            Triple("extNoOp+baseFilter", fallbackFilters, ScannerColumns.coreWithExtendedNoOpIncome),
            Triple("coreAll+baseFilter", fallbackFilters, ScannerColumns.coreAll),
            Triple("baseCols+baseFilter", fallbackFilters, ScannerColumns.baseColumns)
        )
        // Start with the last known-working tier first to avoid wasting requests on rejected column sets
        val preferredStart = workingFullScanTierIndex.coerceIn(0, allTiers.lastIndex)
        val orderedIndices = (preferredStart until allTiers.size) + (0 until preferredStart)

        var activeFilters = primaryFilters
        var activeColumns = ScannerColumns.all
        var firstResponse: com.example.data.remote.TradingViewScanResponse? = null
        for (tierIdx in orderedIndices) {
            if (System.currentTimeMillis() < scannerRateLimitUntilMillis) break
            val (label, candidateFilters, candidateCols) = allTiers[tierIdx]
            val req = TradingViewScanRequest(
                filter = candidateFilters,
                columns = candidateCols,
                range = listOf(0, firstPageSize)
            )
            val resp = executeScannerRequestWithRetry(
                request = req,
                label = label,
                maxAttempts = if (tierIdx == preferredStart) 2 else 1
            )
            if (resp != null && !resp.data.isNullOrEmpty()) {
                workingFullScanTierIndex = tierIdx
                activeFilters = candidateFilters
                activeColumns = candidateCols
                firstResponse = resp
                break
            }
        }
        if (firstResponse == null) return emptyList()

        val firstRows = firstResponse.data.orEmpty()
        if (firstRows.isEmpty()) return emptyList()

        val totalAvailable = (firstResponse.totalCount ?: firstRows.size).coerceAtMost(maxRowsToScan)
        val firstEntities = firstRows.mapNotNull { it.toStockSnapshotEntity(timeframe, nowMillis, activeColumns) }
            .filter { isInDefaultMarketCapUniverse(it.marketCapCr) }

        val mcapColIdx = activeColumns.indexOf("market_cap_basic")
        val reachedBelowMinCap = if (mcapColIdx >= 0) {
            firstRows.lastOrNull()?.d
                ?.num(mcapColIdx)
                ?.let { it > 0.0 && it < DEFAULT_SCAN_MIN_MARKET_CAP_INR.toDouble() }
                ?: false
        } else {
            false
        }

        if (totalAvailable <= firstPageSize || firstRows.size < firstPageSize || reachedBelowMinCap) {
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

        val pageSemaphore = Semaphore(2)
        val remainingEntities = coroutineScope {
            remainingOffsets.map { offset ->
                async {
                    pageSemaphore.withPermit {
                        if (System.currentTimeMillis() < scannerRateLimitUntilMillis) {
                            return@withPermit emptyList()
                        }
                        val range = listOf(offset, (offset + pageSize).coerceAtMost(maxRowsToScan))
                        val req = TradingViewScanRequest(
                            filter = activeFilters,
                            columns = activeColumns,
                            range = range
                        )
                        val resp = executeScannerRequestWithRetry(
                            request = req,
                            label = "page_$offset",
                            maxAttempts = 2
                        ) ?: if (activeColumns != ScannerColumns.baseColumns &&
                            System.currentTimeMillis() >= scannerRateLimitUntilMillis
                        ) {
                            executeScannerRequestWithRetry(
                                request = TradingViewScanRequest(
                                    filter = activeFilters,
                                    columns = ScannerColumns.baseColumns,
                                    range = range
                                ),
                                label = "page_${offset}_baseFallback",
                                maxAttempts = 1
                            )
                        } else null
                        val chunkEntities = resp?.data.orEmpty()
                            .mapNotNull {
                                val colsForResp = if (it.d != null && activeColumns != ScannerColumns.baseColumns && it.d.size == ScannerColumns.baseColumns.size) {
                                    ScannerColumns.baseColumns
                                } else {
                                    activeColumns
                                }
                                it.toStockSnapshotEntity(timeframe, nowMillis, colsForResp)
                            }
                            .filter { isInDefaultMarketCapUniverse(it.marketCapCr) }
                        if (onChunkReady != null && chunkEntities.isNotEmpty()) {
                            runCatching { onChunkReady(ExchangeDeduplicator.deduplicateEntities(chunkEntities)) }
                        }
                        chunkEntities
                    }
                }
            }.awaitAll().flatten()
        }

        val combined = ExchangeDeduplicator.deduplicateEntities(firstEntities + remainingEntities)
        if (combined.isNotEmpty() && (activeColumns == ScannerColumns.all || activeColumns == ScannerColumns.coreWithExtendedNoOpIncome)) {
            DataFreshnessPolicy.markFetched(
                symbol = DataFreshnessPolicy.UNIVERSE_KEY,
                tier = DataTier.TIER_4_QUARTERLY,
                fetchedAtMillis = nowMillis
            )
        }
        return combined
    }

    /**
     * Server-side filtered screener scan paged with `range (offset, offset + pageSize)` (default 0..100)
     * using lightweight [ScannerColumns.LiveFast] columns to avoid pulling the entire universe.
     */
    suspend fun scanFilteredServerSide(
        extraFilters: List<TradingViewFilter>,
        timeframe: ChartTimeframe,
        pageOffset: Int = 0,
        pageSize: Int = 100
    ): List<StockSnapshotEntity> = withContext(Dispatchers.IO) {
        val safeOffset = pageOffset.coerceAtLeast(0)
        val safeSize = pageSize.coerceIn(1, 100)
        val resp = executeScannerRequestWithRetry(
            request = TradingViewScanRequest(
                filter = defaultUniverseFilters() + extraFilters,
                columns = ScannerColumns.LiveFast.columns,
                range = listOf(safeOffset, safeOffset + safeSize)
            ),
            label = "serverFilter_$safeOffset",
            maxAttempts = 1
        ) ?: return@withContext emptyList()
        val now = System.currentTimeMillis()
        val existingBySymbol = entitiesBySymbolCache.ifEmpty { loadExistingBySymbol() }
        val merged = resp.data.orEmpty().mapNotNull { row ->
            mergeFastLiveRow(row, existingBySymbol, timeframe, now, preserveExistingTimeframe = true)
        }
        ExchangeDeduplicator.deduplicateEntities(merged)
    }

    private suspend fun scanPriorityLiveQuoteUpdates(
        timeframe: ChartTimeframe,
        existingBySymbol: Map<String, StockSnapshotEntity>,
        prioritySymbols: Set<String>,
        nowMillis: Long
    ): List<StockSnapshotEntity> = coroutineScope {
        // Fetch the ENTIRE ₹1,000 Cr – ₹2.5 Lakh Cr screener universe (~1,600 stocks) in ONE single
        // lightweight POST instead of 6–8 rapid-fire paged requests, preventing HTTP 429 throttling
        // while keeping every visible, alert-armed, and screener stock updated in real time.
        val sweepEntities = scanFastLiveQuoteUpdates(
            timeframe = timeframe,
            existingBySymbol = existingBySymbol,
            nowMillis = nowMillis
        )
        val updatedSymbols = sweepEntities.mapTo(HashSet(sweepEntities.size * 2)) { it.symbol.uppercase() }

        // Only fire a targeted request for priority symbols that sit outside the default MCap band
        // (e.g., mega-caps > ₹2.5L Cr in Portfolio/Watchlist) and only if not rate-limited.
        val uncoveredTickers = if (System.currentTimeMillis() >= scannerRateLimitUntilMillis) {
            prioritySymbols.asSequence()
                .map { it.trim().uppercase() }
                .filter { it.isNotEmpty() && it !in updatedSymbols && it in existingBySymbol }
                .mapNotNull { clean ->
                    when {
                        clean.endsWith(".NS") -> "NSE:${clean.removeSuffix(".NS")}"
                        clean.endsWith(".BO") -> "BSE:${clean.removeSuffix(".BO")}"
                        else -> "NSE:$clean"
                    }
                }
                .distinct()
                .take(120)
                .toList()
        } else {
            emptyList()
        }

        val targetedEntities = if (uncoveredTickers.isNotEmpty()) {
            executeScannerRequestWithRetry(
                request = TradingViewScanRequest(
                    filter = emptyList(),
                    symbols = TradingViewSymbols(tickers = uncoveredTickers),
                    columns = ScannerColumns.LiveFast.columns,
                    range = listOf(0, uncoveredTickers.size)
                ),
                label = "priorityUncovered",
                maxAttempts = 1
            )?.data.orEmpty().mapNotNull { row ->
                mergeFastLiveRow(row, existingBySymbol, timeframe, nowMillis)
            }
        } else {
            emptyList()
        }

        if (sweepEntities.isEmpty() && targetedEntities.isEmpty()) return@coroutineScope emptyList()
        ExchangeDeduplicator.deduplicateEntities(sweepEntities + targetedEntities)
    }

    private suspend fun scanFastLiveQuoteUpdates(
        timeframe: ChartTimeframe,
        existingBySymbol: Map<String, StockSnapshotEntity>,
        nowMillis: Long
    ): List<StockSnapshotEntity> {
        val pageSize = FAST_LIVE_PAGE_SIZE
        val maxRowsToScan = 6000
        var activeFilters = defaultUniverseFilters()
        var activeColumns = ScannerColumns.LiveFast.columns
        var firstResponse = executeScannerRequestWithRetry(
            request = TradingViewScanRequest(
                filter = activeFilters,
                columns = activeColumns,
                range = listOf(0, pageSize)
            ),
            label = "fastLive0+mcapRange",
            maxAttempts = 2
        )
        if ((firstResponse == null || firstResponse.data.isNullOrEmpty()) &&
            System.currentTimeMillis() >= scannerRateLimitUntilMillis
        ) {
            activeColumns = ScannerColumns.LiveFast.minimalColumns
            firstResponse = executeScannerRequestWithRetry(
                request = TradingViewScanRequest(
                    filter = activeFilters,
                    columns = activeColumns,
                    range = listOf(0, pageSize)
                ),
                label = "fastLive0+minimalCols",
                maxAttempts = 1
            )
        }
        if ((firstResponse == null || firstResponse.data.isNullOrEmpty()) &&
            System.currentTimeMillis() >= scannerRateLimitUntilMillis
        ) {
            activeFilters = baseUniverseFilters()
            activeColumns = ScannerColumns.LiveFast.minimalColumns
            firstResponse = executeScannerRequestWithRetry(
                request = TradingViewScanRequest(
                    filter = activeFilters,
                    columns = activeColumns,
                    range = listOf(0, pageSize)
                ),
                label = "fastLive0+baseFilter",
                maxAttempts = 1
            )
        }
        val firstRows = firstResponse?.data.orEmpty()
        if (firstRows.isEmpty()) return emptyList()

        val totalAvailable = (firstResponse?.totalCount ?: firstRows.size).coerceAtMost(maxRowsToScan)
        val remainingOffsets = mutableListOf<Int>()
        var nextOffset = firstRows.size
        while (firstRows.size >= pageSize && nextOffset < totalAvailable) {
            remainingOffsets.add(nextOffset)
            nextOffset += pageSize
        }

        val remainingRows = if (remainingOffsets.isEmpty()) {
            emptyList()
        } else {
            val acc = ArrayList<TradingViewScanRow>()
            for (offset in remainingOffsets) {
                if (System.currentTimeMillis() < scannerRateLimitUntilMillis) break
                val pageData = executeScannerRequestWithRetry(
                    request = TradingViewScanRequest(
                        filter = activeFilters,
                        columns = activeColumns,
                        range = listOf(offset, (offset + pageSize).coerceAtMost(maxRowsToScan))
                    ),
                    label = "fastLive_$offset",
                    maxAttempts = 1
                )?.data.orEmpty()
                acc.addAll(pageData)
            }
            acc
        }

        val updatedEntities = (firstRows + remainingRows).mapNotNull { row ->
            mergeFastLiveRow(
                row = row,
                existingBySymbol = existingBySymbol,
                timeframe = timeframe,
                nowMillis = nowMillis,
                activeColumns = activeColumns
            )
        }
        return ExchangeDeduplicator.deduplicateEntities(updatedEntities)
    }

    /**
     * Applies a verified 0-delay real-time quote onto a [StockSnapshotEntity], updating price,
     * session OHLC, 52-week bounds, volume, and live intraday VWAP while preserving all multi-timeframe
     * scanner technicals, fundamentals, and candle histories.
     */
    private fun applyRealTimeQuote(
        entity: StockSnapshotEntity,
        quote: RealTimeEquityQuote,
        timeframe: ChartTimeframe,
        preserveExistingTimeframe: Boolean = false
    ): StockSnapshotEntity {
        val effHigh = max(quote.dayHigh, quote.lastPrice)
        val effLow = min(quote.dayLow, quote.lastPrice).coerceAtLeast(0.01)
        val eff52High = max(quote.week52High ?: entity.week52High, max(effHigh, quote.lastPrice))
        val eff52Low = min(quote.week52Low ?: entity.week52Low, min(effLow, quote.lastPrice)).coerceAtLeast(0.01)
        val effVwap = quote.vwap?.takeIf { it.isFinite() && it > 0.0 }
            ?: entity.vwap.takeIf { it.isFinite() && it > 0.0 }
            ?: ((effHigh + effLow + quote.lastPrice) / 3.0)
        return entity.copy(
            lastPrice = quote.lastPrice,
            previousClose = quote.previousClose,
            openPrice = quote.openPrice,
            dayHigh = effHigh,
            dayLow = effLow,
            week52High = eff52High,
            week52Low = eff52Low,
            volume = quote.volume,
            vwap = effVwap,
            lastUpdatedMillis = if (com.example.util.MarketHoursUtil.isIndianMarketOpen(quote.fetchedAtMillis)) {
                max(entity.lastUpdatedMillis, quote.fetchedAtMillis)
            } else {
                max(
                    entity.lastUpdatedMillis,
                    quote.exchangeTimestampMillis.takeIf { it > 0L } ?: entity.lastUpdatedMillis
                )
            },
            activeTimeframeName = if (preserveExistingTimeframe && entity.activeTimeframeName.isNotBlank()) {
                entity.activeTimeframeName
            } else {
                timeframe.name
            }
        )
    }

    @Volatile
    private var lastScannerFastFallbackMillis: Long = 0L

    /**
     * Merges quotes per symbol preferring whichever source carries the newest
     * `exchangeTimestampMillis` (falling back to `fetchedAtMillis` when timestamps are equal or absent).
     */
    private fun storeRealTimeQuoteIfNewer(
        symbol: String,
        incoming: RealTimeEquityQuote
    ): RealTimeEquityQuote {
        val key = symbol.trim().uppercase(Locale.US)
        val existing = realTimeQuotesBySymbol[key]
        if (existing == null) {
            realTimeQuotesBySymbol[key] = incoming
            return incoming
        }
        val inExTs = incoming.exchangeTimestampMillis
        val exExTs = existing.exchangeTimestampMillis
        val inIsDelayed = incoming.source.contains("delayed", ignoreCase = true) ||
            incoming.source.contains("tradingview", ignoreCase = true) ||
            incoming.source.contains("scan", ignoreCase = true)
        val exIsVerifiedLive = exExTs > 0L &&
            !existing.source.contains("delayed", ignoreCase = true) &&
            !existing.source.contains("tradingview", ignoreCase = true) &&
            !existing.source.contains("scan", ignoreCase = true)
        val shouldReplace = when {
            exIsVerifiedLive && inIsDelayed && (incoming.fetchedAtMillis - existing.fetchedAtMillis) <= REALTIME_QUOTE_PROTECT_MS * 2L -> false
            exIsVerifiedLive && inIsDelayed && inExTs <= exExTs -> false
            inExTs > 0L && exExTs > 0L && inExTs != exExTs -> inExTs > exExTs
            inExTs > 0L && exExTs <= 0L -> !inIsDelayed || !exIsVerifiedLive
            inExTs <= 0L && exExTs > 0L -> !inIsDelayed && incoming.fetchedAtMillis > existing.fetchedAtMillis + REALTIME_PRIORITY_CACHE_TTL_MS
            else -> !inIsDelayed && incoming.fetchedAtMillis >= existing.fetchedAtMillis
        }
        return if (shouldReplace) {
            realTimeQuotesBySymbol[key] = incoming
            incoming
        } else {
            existing
        }
    }

    /**
     * Protects fresher 0-delay real-time quotes from being overwritten backward by TradingView's
     * 15-minute-delayed public India scanner (`delayed_streaming_900`).
     */
    private fun applyRealTimeProtection(
        entity: StockSnapshotEntity,
        nowMillis: Long
    ): StockSnapshotEntity {
        val rt = realTimeQuotesBySymbol[entity.symbol] ?: return entity
        if ((nowMillis - rt.fetchedAtMillis) > REALTIME_QUOTE_PROTECT_MS) return entity
        val effHigh = max(rt.dayHigh, rt.lastPrice)
        val effLow = min(rt.dayLow, rt.lastPrice).coerceAtLeast(0.01)
        val eff52High = max(rt.week52High ?: entity.week52High, max(effHigh, rt.lastPrice))
        val eff52Low = min(rt.week52Low ?: entity.week52Low, min(effLow, rt.lastPrice)).coerceAtLeast(0.01)
        val effVwap = rt.vwap?.takeIf { it.isFinite() && it > 0.0 }
            ?: entity.vwap.takeIf { it.isFinite() && it > 0.0 }
            ?: ((effHigh + effLow + rt.lastPrice) / 3.0)
        return entity.copy(
            lastPrice = rt.lastPrice,
            previousClose = rt.previousClose,
            openPrice = rt.openPrice,
            dayHigh = effHigh,
            dayLow = effLow,
            week52High = eff52High,
            week52Low = eff52Low,
            volume = rt.volume,
            vwap = effVwap,
            lastUpdatedMillis = max(entity.lastUpdatedMillis, rt.fetchedAtMillis)
        )
    }

    private suspend fun fetchDirectNseLiveQuotesIfDue(
        existingBySymbol: Map<String, StockSnapshotEntity>,
        timeframe: ChartTimeframe,
        nowMillis: Long,
        force: Boolean = false
    ): Map<String, StockSnapshotEntity> {
        if (existingBySymbol.isEmpty()) return emptyMap()
        if (!force && lastNseBulkFetchMillis > 0L &&
            (nowMillis - lastNseBulkFetchMillis) < REALTIME_NSE_BULK_MIN_INTERVAL_MS
        ) {
            return emptyMap()
        }
        return withTimeoutOrNull(4_500L) {
            fetchDirectNseLiveQuotes(existingBySymbol, timeframe, nowMillis)
        }.orEmpty()
    }

    /**
     * Initializes an NSE India session cookie once via `https://www.nseindia.com` using the
     * persistent [CookieJar] on [NetworkModule.sharedHttpClient]. Subsequent NSE batch calls
     * reuse those cookies automatically without manually building Cookie headers.
     */
    private fun ensureNseCookieSession(nowMillis: Long): Boolean {
        if (NetworkModule.hasSessionCookiesForHost("nseindia.com") &&
            (nowMillis - nseSessionCookieFetchedMillis) < 4L * 60L * 1000L
        ) {
            return true
        }
        val client = NetworkModule.sharedHttpClient
        return runCatching {
            val homeReq = Request.Builder()
                .url("https://www.nseindia.com/")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            client.newCall(homeReq).execute().use { resp ->
                val ok = resp.isSuccessful || NetworkModule.hasSessionCookiesForHost("nseindia.com")
                if (ok) {
                    nseSessionCookieFetchedMillis = nowMillis
                }
                ok
            }
        }.getOrDefault(false)
    }

    /**
     * NSE Direct Session-Cookie Batch Feed: initializes session cookie once from `https://www.nseindia.com`
     * via the shared OkHttpClient's persistent CookieJar and fetches `NIFTY 500` (with `NIFTY TOTAL MARKET`
     * fallback) in a single low-latency JSON batch to update hundreds of NSE stocks at once.
     */
    private fun fetchDirectNseLiveQuotes(
        existingBySymbol: Map<String, StockSnapshotEntity>,
        timeframe: ChartTimeframe,
        nowMillis: Long
    ): Map<String, StockSnapshotEntity> {
        val client = NetworkModule.sharedHttpClient
        if (!ensureNseCookieSession(nowMillis)) return emptyMap()

        val indexEndpoints = listOf(
            "https://www.nseindia.com/api/equity-stockIndices?index=NIFTY%20500",
            "https://www.nseindia.com/api/equity-stockIndices?index=NIFTY%20TOTAL%20MARKET"
        )
        for (url in indexEndpoints) {
            val updated = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Referer", "https://www.nseindia.com/market-data/live-equity-market")
                    .header("Cache-Control", "no-cache, no-store, max-age=0")
                    .header("Pragma", "no-cache")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        NetworkModule.clearSessionCookiesForHost("nseindia.com")
                        nseSessionCookieFetchedMillis = 0L
                        return@runCatching emptyMap<String, StockSnapshotEntity>()
                    }
                    if (!resp.isSuccessful) return@runCatching emptyMap<String, StockSnapshotEntity>()
                    val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching emptyMap<String, StockSnapshotEntity>()
                    val dataArr = JSONObject(body).optJSONArray("data") ?: return@runCatching emptyMap<String, StockSnapshotEntity>()
                    val out = HashMap<String, StockSnapshotEntity>(dataArr.length() * 2)
                    for (i in 0 until dataArr.length()) {
                        val item = dataArr.optJSONObject(i) ?: continue
                        val rawSym = item.optString("symbol").trim().uppercase(Locale.US)
                        if (rawSym.isBlank() || rawSym.contains(' ')) continue
                        val symbol = "$rawSym.NS"
                        val existing = existingBySymbol[symbol] ?: continue
                        val ltp = item.optDouble("lastPrice", Double.NaN).takeIf { it.isFinite() && it > 0.0 } ?: continue
                        val prevClose = item.optDouble("previousClose", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 } ?: existing.previousClose
                        val open = item.optDouble("open", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 } ?: existing.openPrice
                        val high = item.optDouble("dayHigh", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 } ?: max(ltp, existing.dayHigh)
                        val low = item.optDouble("dayLow", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 } ?: min(ltp, existing.dayLow)
                        val vol = item.optLong("totalTradedVolume", -1L).takeIf { it >= 0L } ?: existing.volume
                        val w52High = item.optDouble("yearHigh", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 }
                            ?.let { max(it, max(high, ltp)) }
                        val w52Low = item.optDouble("yearLow", Double.NaN)
                            .takeIf { it.isFinite() && it > 0.0 }
                            ?.let { min(it, min(low, ltp)).coerceAtLeast(0.01) }
                        val exchangeTs = item.optString("lastUpdateTime", "").trim().takeIf { it.isNotEmpty() }?.let { rawTime ->
                            runCatching {
                                com.example.util.MarketHoursUtil.istDateFormat("dd-MMM-yyyy HH:mm:ss", Locale.US).parse(rawTime)?.time ?: 0L
                            }.getOrDefault(0L)
                        } ?: 0L
                        val rtQuote = RealTimeEquityQuote(
                            lastPrice = ltp,
                            previousClose = prevClose,
                            openPrice = open,
                            dayHigh = high,
                            dayLow = low,
                            volume = vol,
                            week52High = w52High,
                            week52Low = w52Low,
                            vwap = null,
                            fetchedAtMillis = nowMillis,
                            source = "NSE Live Batch",
                            exchangeTimestampMillis = exchangeTs
                        )
                        val mergedQuote = storeRealTimeQuoteIfNewer(symbol, rtQuote)
                        out[symbol] = applyRealTimeQuote(existing, mergedQuote, timeframe)
                    }
                    out
                }
            }.getOrDefault(emptyMap())
            if (updated.isNotEmpty()) {
                lastNseBulkFetchMillis = nowMillis
                return updated
            }
        }
        return emptyMap()
    }

    /**
     * Initializes Yahoo Finance session cookies (`fc.yahoo.com`) and crumb (`v1/test/getcrumb`)
     * via the shared [NetworkModule.sharedHttpClient] persistent CookieJar so batched `v7/finance/quote`
     * calls return all requested NSE symbols in ~150ms per request without 401/403 throttling.
     */
    private fun ensureYahooCrumb(nowMillis: Long): String {
        val existing = yahooCrumbValue
        if (existing.isNotBlank() && (nowMillis - yahooCrumbFetchedMillis) < YAHOO_CRUMB_TTL_MS) {
            return existing
        }
        val client = NetworkModule.sharedHttpClient
        runCatching {
            val cookieReq = Request.Builder()
                .url("https://fc.yahoo.com")
                .header("Accept", "text/html,application/xhtml+xml,*/*")
                .build()
            client.newCall(cookieReq).execute().use { /* CookieJar captures A3/A1 session cookie */ }
        }
        val fetchedCrumb = runCatching {
            val crumbReq = Request.Builder()
                .url("https://query1.finance.yahoo.com/v1/test/getcrumb")
                .header("Accept", "text/plain, */*")
                .build()
            client.newCall(crumbReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                resp.body?.string()?.trim().orEmpty()
            }
        }.getOrDefault("")
        if (fetchedCrumb.isNotBlank() && !fetchedCrumb.startsWith("{") && !fetchedCrumb.startsWith("<")) {
            yahooCrumbValue = fetchedCrumb
            yahooCrumbFetchedMillis = nowMillis
        }
        return yahooCrumbValue
    }

    /**
     * Single batched Fast Lane quote request (`https://query1.finance.yahoo.com/v7/finance/quote?symbols=...`)
     * returning real-time 0-delay quotes (`exchangeDataDelayedBy == 0`) for up to 45 visible symbols
     * in one ~150ms round-trip, with automatic `query2` mirror fallback and `.use {}` response closing.
     */
    private fun fetchYahooV7BatchQuotes(
        symbols: Set<String>,
        existingBySymbol: Map<String, StockSnapshotEntity>,
        nowMillis: Long
    ): Map<String, RealTimeEquityQuote> {
        if (symbols.isEmpty()) return emptyMap()
        val nseAndBse = symbols.asSequence()
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() && !it.endsWith(".BO") } // Yahoo delays .BO by 15m; .BO uses Google Finance Live
            .distinct()
            .take(FAST_LANE_MAX_SYMBOLS)
            .toList()
        if (nseAndBse.isEmpty()) return emptyMap()

        val client = NetworkModule.sharedHttpClient
        val fields = "symbol,regularMarketPrice,regularMarketChange,regularMarketChangePercent,regularMarketPreviousClose,regularMarketDayHigh,regularMarketDayLow,regularMarketVolume,regularMarketTime,exchangeDataDelayedBy"
        val crumb = ensureYahooCrumb(nowMillis)
        val crumbParam = if (crumb.isNotBlank()) "&crumb=${java.net.URLEncoder.encode(crumb, "UTF-8")}" else ""
        val hosts = listOf("query1.finance.yahoo.com", "query2.finance.yahoo.com")
        val combinedOut = HashMap<String, RealTimeEquityQuote>(nseAndBse.size * 2)

        for (chunk in nseAndBse.chunked(YAHOO_V7_BATCH_CHUNK_SIZE)) {
            val encodedSymbols = java.net.URLEncoder.encode(chunk.joinToString(","), "UTF-8")
            var chunkParsed: Map<String, RealTimeEquityQuote> = emptyMap()
            for (host in hosts) {
                val url = "https://$host/v7/finance/quote?symbols=$encodedSymbols&fields=$fields$crumbParam"
                val parsed = runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("Accept", "application/json, text/plain, */*")
                        .header("Cache-Control", "no-cache, no-store, max-age=0")
                        .header("Pragma", "no-cache")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.code == 401 || resp.code == 403) {
                            yahooCrumbValue = ""
                            yahooCrumbFetchedMillis = 0L
                            NetworkModule.clearSessionCookiesForHost("yahoo.com")
                            return@runCatching emptyMap<String, RealTimeEquityQuote>()
                        }
                        if (!resp.isSuccessful) return@runCatching emptyMap<String, RealTimeEquityQuote>()
                        val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching emptyMap<String, RealTimeEquityQuote>()
                        val results = JSONObject(body)
                            .optJSONObject("quoteResponse")
                            ?.optJSONArray("result")
                            ?: return@runCatching emptyMap<String, RealTimeEquityQuote>()
                        val out = HashMap<String, RealTimeEquityQuote>(results.length() * 2)
                        for (i in 0 until results.length()) {
                            val item = results.optJSONObject(i) ?: continue
                            val sym = item.optString("symbol").trim().uppercase(Locale.US)
                            if (sym.isEmpty()) continue
                            val delayMins = item.optInt("exchangeDataDelayedBy", 0).coerceAtLeast(0)
                            if (delayMins > 0) continue
                            val existing = existingBySymbol[sym] ?: continue
                            val ltp = item.optDouble("regularMarketPrice", Double.NaN)
                                .takeIf { it.isFinite() && it > 0.0 } ?: continue
                            val metaChange = item.optDouble("regularMarketChange", Double.NaN).takeIf { it.isFinite() }
                            val rawPrev = item.optDouble("regularMarketPreviousClose", Double.NaN)
                                .takeIf { it.isFinite() && it > 0.0 }
                            val prevClose = when {
                                rawPrev != null -> rawPrev
                                metaChange != null && (ltp - metaChange) > 0.0 -> ltp - metaChange
                                else -> existing.previousClose
                            }
                            val open = existing.openPrice.takeIf { it > 0.0 } ?: ltp
                            val high = item.optDouble("regularMarketDayHigh", Double.NaN)
                                .takeIf { it.isFinite() && it > 0.0 } ?: max(ltp, existing.dayHigh)
                            val low = item.optDouble("regularMarketDayLow", Double.NaN)
                                .takeIf { it.isFinite() && it > 0.0 } ?: min(ltp, existing.dayLow)
                            val vol = item.optLong("regularMarketVolume", -1L)
                                .takeIf { it >= 0L } ?: existing.volume
                            val w52High = existing.week52High.takeIf { it > 0.0 }
                                ?.let { max(it, max(high, ltp)) }
                            val w52Low = existing.week52Low.takeIf { it > 0.0 }
                                ?.let { min(it, min(low, ltp)).coerceAtLeast(0.01) }
                            val exchangeTs = item.optLong("regularMarketTime", 0L)
                                .takeIf { it > 0L }?.times(1000L) ?: 0L
                            out[sym] = RealTimeEquityQuote(
                                lastPrice = ltp,
                                previousClose = prevClose,
                                openPrice = open,
                                dayHigh = max(high, ltp),
                                dayLow = min(low, ltp).coerceAtLeast(0.01),
                                volume = vol,
                                week52High = w52High,
                                week52Low = w52Low,
                                vwap = null,
                                fetchedAtMillis = nowMillis,
                                source = "Yahoo v7 Batch",
                                exchangeTimestampMillis = exchangeTs
                            )
                        }
                        out
                    }
                }.getOrDefault(emptyMap())
                if (parsed.isNotEmpty()) {
                    chunkParsed = parsed
                    break
                }
            }
            if (chunkParsed.isNotEmpty()) {
                combinedOut.putAll(chunkParsed)
            }
        }
        return combinedOut
    }

    /**
     * Fetches genuine 0-delay real-time equity quotes for visible screener results, watchlist,
     * portfolio, and alert symbols using single-request Yahoo v7 batch first (~150ms), then
     * per-symbol deduplicated 0-delay fallback for any missed/BSE symbols.
     */
    private suspend fun fetchRealTimePriorityQuotes(
        baseBySymbol: Map<String, StockSnapshotEntity>,
        prioritySymbols: Set<String>,
        alreadyFreshSymbols: Set<String>,
        timeframe: ChartTimeframe,
        nowMillis: Long,
        forceRefresh: Boolean,
        maxTargets: Int = 48,
        skipV7Batch: Boolean = false
    ): Map<String, StockSnapshotEntity> = coroutineScope {
        if (baseBySymbol.isEmpty()) return@coroutineScope emptyMap()
        val orderedTargets = LinkedHashSet<String>(maxTargets + 8)
        for (raw in prioritySymbols) {
            if (orderedTargets.size >= maxTargets) break
            val sym = raw.trim().uppercase(Locale.US)
            if (sym.isEmpty() || sym in alreadyFreshSymbols) continue
            val resolvedSym = when {
                sym in baseBySymbol -> sym
                !sym.contains('.') && "$sym.NS" in baseBySymbol -> "$sym.NS"
                !sym.contains('.') && "$sym.BO" in baseBySymbol -> "$sym.BO"
                else -> continue
            }
            if (resolvedSym in alreadyFreshSymbols) continue
            if (!forceRefresh) {
                val cachedRt = realTimeQuotesBySymbol[resolvedSym]
                if (cachedRt != null && (nowMillis - cachedRt.fetchedAtMillis) < REALTIME_PRIORITY_CACHE_TTL_MS) {
                    continue
                }
            }
            orderedTargets.add(resolvedSym)
        }
        if (orderedTargets.isEmpty()) return@coroutineScope emptyMap()

        val out = HashMap<String, StockSnapshotEntity>(orderedTargets.size * 2)
        if (!skipV7Batch) {
            val v7Quotes = fetchYahooV7BatchQuotes(
                symbols = orderedTargets,
                existingBySymbol = baseBySymbol,
                nowMillis = nowMillis
            )
            for ((sym, quote) in v7Quotes) {
                val existing = baseBySymbol[sym] ?: continue
                val mergedQuote = storeRealTimeQuoteIfNewer(sym, quote)
                out[sym] = applyRealTimeQuote(existing, mergedQuote, timeframe)
                orderedTargets.remove(sym)
            }
        }
        if (orderedTargets.isEmpty()) return@coroutineScope out

        val sem = Semaphore(6)
        val results = orderedTargets.map { sym ->
            async {
                sem.withPermit {
                    val existing = baseBySymbol[sym] ?: return@withPermit null
                    val quote = fetchSingleRealTimeEquityQuoteDeduplicated(
                        symbol = sym,
                        existing = existing,
                        nowMillis = nowMillis
                    ) ?: return@withPermit null
                    val mergedQuote = storeRealTimeQuoteIfNewer(sym, quote)
                    sym to applyRealTimeQuote(existing, mergedQuote, timeframe)
                }
            }
        }.awaitAll().filterNotNull()

        for ((sym, entity) in results) {
            out[sym] = entity
        }
        out
    }

    /**
     * Deduplicates concurrent in-flight per-symbol quote requests so Fast Lane, Screener, and
     * Portfolio never issue duplicate simultaneous HTTP calls for the same stock symbol.
     */
    private suspend fun fetchSingleRealTimeEquityQuoteDeduplicated(
        symbol: String,
        existing: StockSnapshotEntity,
        nowMillis: Long
    ): RealTimeEquityQuote? {
        val deferred = CompletableDeferred<RealTimeEquityQuote?>()
        val inFlight = inFlightSingleQuotes.putIfAbsent(symbol, deferred)
        if (inFlight != null) {
            return runCatching { inFlight.await() }.getOrNull()
        }
        return try {
            val result = fetchSingleRealTimeEquityQuote(symbol, existing, nowMillis)
            deferred.complete(result)
            result
        } catch (e: CancellationException) {
            deferred.cancel(e)
            throw e
        } catch (t: Throwable) {
            deferred.complete(null)
            null
        } finally {
            inFlightSingleQuotes.remove(symbol, deferred)
        }
    }

    private suspend fun fetchSingleRealTimeEquityQuote(
        symbol: String,
        existing: StockSnapshotEntity,
        nowMillis: Long
    ): RealTimeEquityQuote? {
        val isBse = symbol.endsWith(".BO")
        val ticker = symbol.substringBefore('.').trim().uppercase()
        if (ticker.isEmpty()) return null

        suspend fun fetchYahooZeroDelay(yahooSym: String): RealTimeEquityQuote? {
            val chart = withTimeoutOrNull(2_400L) {
                fetchChartWithFallback(
                    symbol = yahooSym,
                    interval = "1m",
                    range = "1d",
                    cacheBuster = nowMillis
                )
            } ?: return null
            val meta = chart.meta ?: return null
            val delayMins = (meta.exchangeDataDelayedBy ?: 0).coerceAtLeast(0)
            if (delayMins > 0) return null

            val quoteArr = chart.indicators?.quote?.firstOrNull()
            val closes = quoteArr?.close.orEmpty()
            val opens = quoteArr?.open.orEmpty()
            val highs = quoteArr?.high.orEmpty()
            val lows = quoteArr?.low.orEmpty()
            val vols = quoteArr?.volume.orEmpty()

            val lastBarClose = closes.lastOrNull { it != null && it.isFinite() && it > 0.0 }
            val ltp = meta.regularMarketPrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: lastBarClose
                ?: return null
            val metaChange = meta.regularMarketChange?.takeIf { it.isFinite() }
            val prevClose = when {
                metaChange != null && (ltp - metaChange) > 0.0 -> ltp - metaChange
                meta.previousClose != null && meta.previousClose.isFinite() && meta.previousClose > 0.0 -> meta.previousClose
                meta.chartPreviousClose != null && meta.chartPreviousClose.isFinite() && meta.chartPreviousClose > 0.0 -> meta.chartPreviousClose
                else -> existing.previousClose
            }
            val firstBarOpen = opens.firstOrNull { it != null && it.isFinite() && it > 0.0 }
            val open = firstBarOpen ?: existing.openPrice
            val high = meta.regularMarketDayHigh?.takeIf { it.isFinite() && it > 0.0 }
                ?: highs.filterNotNull().filter { it.isFinite() && it > 0.0 }.maxOrNull()?.let { max(it, ltp) }
                ?: max(ltp, existing.dayHigh)
            val low = meta.regularMarketDayLow?.takeIf { it.isFinite() && it > 0.0 }
                ?: lows.filterNotNull().filter { it.isFinite() && it > 0.0 }.minOrNull()?.let { min(it, ltp) }
                ?: min(ltp, existing.dayLow)
            val vol = meta.regularMarketVolume?.takeIf { it >= 0L } ?: existing.volume

            var pvSum = 0.0
            var volSum = 0.0
            val barCount = minOf(highs.size, lows.size, closes.size, vols.size)
            for (i in 0 until barCount) {
                val bh = highs[i] ?: continue
                val bl = lows[i] ?: continue
                val bc = closes[i] ?: continue
                val bv = vols[i] ?: continue
                if (bh.isFinite() && bl.isFinite() && bc.isFinite() && bv > 0L) {
                    pvSum += ((bh + bl + bc) / 3.0) * bv.toDouble()
                    volSum += bv.toDouble()
                }
            }
            val liveVwap = if (volSum > 0.0) (pvSum / volSum).takeIf { it.isFinite() && it > 0.0 } else null

            val exchangeTs = meta.regularMarketTime?.takeIf { it > 0L }?.times(1000L) ?: 0L
            return RealTimeEquityQuote(
                lastPrice = ltp,
                previousClose = prevClose,
                openPrice = open,
                dayHigh = max(high, ltp),
                dayLow = min(low, ltp).coerceAtLeast(0.01),
                volume = vol,
                week52High = max(existing.week52High, max(high, ltp)),
                week52Low = min(existing.week52Low, min(low, ltp)).coerceAtLeast(0.01),
                vwap = liveVwap,
                fetchedAtMillis = nowMillis,
                source = "Yahoo NSE Live",
                exchangeTimestampMillis = exchangeTs
            )
        }

        fun fetchNseSingleQuote(): RealTimeEquityQuote? {
            if (!NetworkModule.hasSessionCookiesForHost("nseindia.com")) return null
            val client = NetworkModule.sharedHttpClient
            return runCatching {
                val encoded = java.net.URLEncoder.encode(ticker, "UTF-8")
                val req = Request.Builder()
                    .url("https://www.nseindia.com/api/quote-equity?symbol=$encoded")
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Referer", "https://www.nseindia.com/get-quotes/equity?symbol=$encoded")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        NetworkModule.clearSessionCookiesForHost("nseindia.com")
                        nseSessionCookieFetchedMillis = 0L
                        return@runCatching null
                    }
                    if (!resp.isSuccessful) return@runCatching null
                    val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching null
                    val root = JSONObject(body)
                    val priceInfo = root.optJSONObject("priceInfo") ?: return@runCatching null
                    val ltp = priceInfo.optDouble("lastPrice", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
                        ?: return@runCatching null
                    val prevClose = priceInfo.optDouble("previousClose", Double.NaN)
                        .takeIf { it.isFinite() && it > 0.0 } ?: existing.previousClose
                    val open = priceInfo.optDouble("open", Double.NaN)
                        .takeIf { it.isFinite() && it > 0.0 } ?: existing.openPrice
                    val vwap = priceInfo.optDouble("vwap", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
                    val intra = priceInfo.optJSONObject("intraDayHighLow")
                    val high = intra?.optDouble("max", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                        ?: max(ltp, existing.dayHigh)
                    val low = intra?.optDouble("min", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                        ?: min(ltp, existing.dayLow)
                    val w52 = priceInfo.optJSONObject("weekHighLow")
                    val w52High = w52?.optDouble("max", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                    val w52Low = w52?.optDouble("min", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                    val vol = root.optJSONObject("preOpenMarket")?.optLong("totalTradedVolume", -1L)
                        ?.takeIf { it > existing.volume }
                        ?: existing.volume
                    RealTimeEquityQuote(
                        lastPrice = ltp,
                        previousClose = prevClose,
                        openPrice = open,
                        dayHigh = max(high, ltp),
                        dayLow = min(low, ltp).coerceAtLeast(0.01),
                        volume = vol,
                        week52High = w52High,
                        week52Low = w52Low,
                        vwap = vwap,
                        fetchedAtMillis = nowMillis,
                        source = "NSE Equity Live"
                    )
                }
            }.getOrNull()
        }

        fun fetchGoogleFinanceLive(exchangeCode: String): RealTimeEquityQuote? {
            val client = NetworkModule.sharedHttpClient
            return runCatching {
                val encoded = java.net.URLEncoder.encode(ticker, "UTF-8")
                val req = Request.Builder()
                    .url("https://www.google.com/finance/quote/$encoded:$exchangeCode?hl=en")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val html = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching null
                    val price = Regex("""data-last-price="([\d.,]+)"""").find(html)
                        ?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
                        ?.takeIf { it.isFinite() && it > 0.0 } ?: return@runCatching null
                    val prevClose = Regex("""data-previous-close="([\d.,]+)"""").find(html)
                        ?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
                        ?.takeIf { it.isFinite() && it > 0.0 } ?: existing.previousClose
                    RealTimeEquityQuote(
                        lastPrice = price,
                        previousClose = prevClose,
                        openPrice = existing.openPrice,
                        dayHigh = max(existing.dayHigh, price),
                        dayLow = min(existing.dayLow, price).coerceAtLeast(0.01),
                        volume = existing.volume,
                        week52High = max(existing.week52High, price),
                        week52Low = min(existing.week52Low, price).coerceAtLeast(0.01),
                        vwap = null,
                        fetchedAtMillis = nowMillis,
                        source = "Google Finance Live"
                    )
                }
            }.getOrNull()
        }

        return if (!isBse) {
            fetchYahooZeroDelay(symbol)
                ?: fetchNseSingleQuote()
                ?: fetchGoogleFinanceLive("NSE")
        } else {
            fetchGoogleFinanceLive("BOM")
                ?: fetchYahooZeroDelay("$ticker.NS")
                ?: fetchYahooZeroDelay(symbol)
        }
    }

    private fun mergeFastLiveRow(
        row: TradingViewScanRow,
        existingBySymbol: Map<String, StockSnapshotEntity>,
        timeframe: ChartTimeframe,
        nowMillis: Long,
        preserveExistingTimeframe: Boolean = false,
        activeColumns: List<String> = ScannerColumns.LiveFast.columns
    ): StockSnapshotEntity? {
        val cols = row.d ?: return null
        val colIndex = activeColumns.withIndex().associate { it.value to it.index }
        fun idx(name: String): Int = colIndex[name] ?: -1

        val rawExchange = (cols.str(idx("exchange"))
            ?: row.s?.substringBefore(':', missingDelimiterValue = ""))
            ?.trim()?.uppercase()
            ?: return null
        if (rawExchange != "NSE" && rawExchange != "BSE") return null

        val ticker = (cols.str(idx("name"))
            ?: row.s?.substringAfter(':', missingDelimiterValue = ""))
            ?.trim()?.uppercase()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        val symbolSuffix = if (rawExchange == "BSE") "BO" else "NS"
        val symbol = "$ticker.$symbolSuffix"
        val existing = existingBySymbol[symbol] ?: return null

        // Strict source separation: TradingView free NSE data is 15-min delayed.
        // Never overwrite existing live price / Day% / OHLC / Volume with TradingView values;
        // only update delayed technical indicators & multi-horizon returns.
        val hasExistingLivePrice = existing.lastPrice.isFinite() && existing.lastPrice > 0.0
        val tvClose = cols.num(idx("close"))?.takeIf { it.isFinite() && it > 0.0 }
        val tvChangePct = cols.num(idx("change"))?.takeIf { it.isFinite() }

        val lastPrice: Double
        val prevClose: Double
        val openPrice: Double
        val dayHigh: Double
        val dayLow: Double
        val volume: Long
        val weekAvgVol: Long
        if (hasExistingLivePrice) {
            lastPrice = existing.lastPrice
            prevClose = existing.previousClose
            openPrice = existing.openPrice
            dayHigh = existing.dayHigh
            dayLow = existing.dayLow
            volume = existing.volume
            weekAvgVol = existing.weekAvgVolume
        } else {
            lastPrice = tvClose ?: return null
            val changePct = tvChangePct ?: 0.0
            prevClose = if (changePct > -99.9) {
                (lastPrice / (1.0 + (changePct / 100.0))).coerceAtLeast(0.01)
            } else {
                lastPrice
            }
            openPrice = cols.num(idx("open"))?.takeIf { it.isFinite() && it > 0.0 } ?: prevClose
            dayHigh = cols.num(idx("high"))?.takeIf { it.isFinite() && it > 0.0 } ?: max(lastPrice, openPrice)
            dayLow = cols.num(idx("low"))?.takeIf { it.isFinite() && it > 0.0 } ?: min(lastPrice, openPrice)
            volume = cols.num(idx("volume"))?.toLong()?.coerceAtLeast(0L) ?: 0L
            val relVol10d = cols.num(idx("relative_volume_10d_calc"))?.takeIf { it > 0.0 }
            weekAvgVol = when {
                relVol10d != null && relVol10d > 0.02 && volume > 0L ->
                    (volume.toDouble() / relVol10d).roundToLong().coerceAtLeast(1L)
                else -> existing.weekAvgVolume
            }
        }

        val localPe = CandleMergeUtil.computeLocalPe(lastPrice, existing.eps, existing.peRatio)
        val localMarketCapCr = CandleMergeUtil.computeLocalMarketCapCr(
            price = lastPrice,
            sharesOutstanding = existing.sharesOutstanding,
            fallbackMarketCapCr = existing.marketCapCr
        )

        val merged = existing.copy(
            lastPrice = lastPrice,
            previousClose = prevClose,
            openPrice = openPrice,
            dayHigh = dayHigh,
            dayLow = dayLow,
            week52High = max(existing.week52High, max(dayHigh, lastPrice)),
            week52Low = min(existing.week52Low.takeIf { it > 0.0 } ?: dayLow, min(dayLow, lastPrice)).coerceAtLeast(0.01),
            volume = volume,
            weekAvgVolume = weekAvgVol,
            marketCapCr = localMarketCapCr,
            peRatio = localPe,
            lastUpdatedMillis = nowMillis,
            rsi14 = cols.num(idx("RSI")) ?: existing.rsi14,
            macdLine = cols.num(idx("MACD.macd")) ?: existing.macdLine,
            macdSignal = cols.num(idx("MACD.signal")) ?: existing.macdSignal,
            vwap = existing.vwap.takeIf { it.isFinite() && it > 0.0 }
                ?: cols.num(idx("VWAP"))?.takeIf { it.isFinite() && it > 0.0 }
                ?: ((dayHigh + dayLow + lastPrice) / 3.0),
            ema20 = cols.num(idx("EMA20")) ?: existing.ema20,
            ema50 = cols.num(idx("EMA50")) ?: existing.ema50,
            recAllDaily = cols.num(idx("Recommend.All")) ?: existing.recAllDaily,
            recAll1m = cols.num(idx("Recommend.All|1")) ?: existing.recAll1m,
            recAll5m = cols.num(idx("Recommend.All|5")) ?: existing.recAll5m,
            recAll15m = cols.num(idx("Recommend.All|15")) ?: existing.recAll15m,
            recAll30m = cols.num(idx("Recommend.All|30")) ?: existing.recAll30m,
            recAll1h = cols.num(idx("Recommend.All|60")) ?: existing.recAll1h,
            recAll1w = cols.num(idx("Recommend.All|1W")) ?: existing.recAll1w,
            activeTimeframeName = if (preserveExistingTimeframe && existing.activeTimeframeName.isNotBlank()) {
                existing.activeTimeframeName
            } else {
                timeframe.name
            },
            perf1wPct = cols.num(idx("Perf.W")) ?: existing.perf1wPct,
            perf1mPct = cols.num(idx("Perf.1M")) ?: existing.perf1mPct,
            perf3mPct = cols.num(idx("Perf.3M")) ?: existing.perf3mPct,
            perf6mPct = cols.num(idx("Perf.6M")) ?: existing.perf6mPct,
            perf1yPct = cols.num(idx("Perf.Y")) ?: existing.perf1yPct,
            perf3yPct = cols.num(idx("Perf.3Y")) ?: existing.perf3yPct,
            perf5yPct = cols.num(idx("Perf.5Y")) ?: existing.perf5yPct
        )
        return applyRealTimeProtection(merged, nowMillis)
    }

    internal fun parseScannerRows(
        rows: List<TradingViewScanRow>,
        timeframe: ChartTimeframe,
        nowMillis: Long,
        activeColumns: List<String> = ScannerColumns.all
    ): List<StockSnapshotEntity> {
        val rawEntities = rows.mapNotNull { it.toStockSnapshotEntity(timeframe, nowMillis, activeColumns) }
        AnalystRatingHub.flushStaged(forcePersist = false)
        return ExchangeDeduplicator.deduplicateEntities(rawEntities)
    }

    private fun TradingViewScanRow.toStockSnapshotEntity(
        timeframe: ChartTimeframe,
        nowMillis: Long,
        activeColumns: List<String> = ScannerColumns.all
    ): StockSnapshotEntity? {
        val cols = d ?: return null
        val colIndex = activeColumns.withIndex().associate { it.value to it.index }
        fun idx(name: String): Int = colIndex[name] ?: -1

        val rawExchange = (cols.str(idx("exchange"))
            ?: s?.substringBefore(':', missingDelimiterValue = ""))
            ?.trim()?.uppercase()
            ?: return null
        if (rawExchange != "NSE" && rawExchange != "BSE") return null

        val ticker = (cols.str(idx("name"))
            ?: s?.substringAfter(':', missingDelimiterValue = ""))
            ?.trim()?.uppercase()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        val lastPrice = cols.num(idx("close"))?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val changePct = cols.num(idx("change"))?.takeIf { it.isFinite() } ?: 0.0
        val prevClose = if (changePct > -99.9) {
            (lastPrice / (1.0 + (changePct / 100.0))).coerceAtLeast(0.01)
        } else {
            lastPrice
        }

        val openPrice = cols.num(idx("open"))?.takeIf { it.isFinite() && it > 0.0 } ?: prevClose
        val dayHigh = cols.num(idx("high"))?.takeIf { it.isFinite() && it > 0.0 } ?: max(openPrice, lastPrice)
        val dayLow = cols.num(idx("low"))?.takeIf { it.isFinite() && it > 0.0 } ?: min(openPrice, lastPrice)
        val w52High = max(cols.num(idx("price_52_week_high")) ?: dayHigh, max(dayHigh, lastPrice))
        val w52Low = min(
            cols.num(idx("price_52_week_low"))?.takeIf { it > 0.0 } ?: dayLow,
            min(dayLow, lastPrice)
        ).coerceAtLeast(0.01)

        val volume = cols.num(idx("volume"))?.toLong()?.coerceAtLeast(0L) ?: 0L
        val avgVol10d = cols.num(idx("average_volume_10d_calc"))?.toLong()?.coerceAtLeast(0L) ?: 0L
        val avgVol30d = cols.num(idx("average_volume_30d_calc"))?.toLong()?.coerceAtLeast(0L) ?: 0L
        val vol1W = cols.num(idx("volume|1W"))?.toLong()?.coerceAtLeast(0L) ?: 0L
        val relVol10d = cols.num(idx("relative_volume_10d_calc"))?.takeIf { it > 0.0 }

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

        val marketCapBasic = cols.num(idx("market_cap_basic"))
        val marketCapCr = marketCapBasic
            ?.takeIf { it > 0.0 }
            ?.let { (it / 10_000_000.0).roundToLong().coerceAtLeast(0L) }
            ?: curatedMeta?.marketCapCr
            ?: 0L

        val companyName = cols.str(idx("description"))?.trim()?.takeIf { it.isNotEmpty() }
            ?: curatedMeta?.companyName
            ?: ticker
        val sector = curatedMeta?.sector ?: normalizeSector(cols.str(idx("sector")))

        val peRatio = cols.num(idx("price_earnings_ttm"))?.takeIf { it > 0.0 && it < 1000.0 }
            ?: curatedMeta?.fundamentals?.peRatio
            ?: 22.0
        val roePct = cols.num(idx("return_on_equity"))
            ?: curatedMeta?.fundamentals?.roePct
            ?: 14.0
        val revYoyTtm = cols.num(idx("total_revenue_yoy_growth_ttm"))
        val epsYoyTtm = cols.num(idx("earnings_per_share_diluted_yoy_growth_ttm"))
        val epsYoyFq = cols.num(idx("earnings_per_share_diluted_yoy_growth_fq"))
        val epsQoqFq = cols.num(idx("earnings_per_share_diluted_qoq_growth_fq"))

        val salesQoqFq = cols.num(idx("total_revenue_qoq_growth_fq"))
        val salesYoyFq = cols.num(idx("total_revenue_yoy_growth_fq"))
        val salesYoyFy = cols.num(idx("total_revenue_yoy_growth_fy"))
        val profitQoqFq = cols.num(idx("net_income_qoq_growth_fq"))
        val profitYoyFq = cols.num(idx("net_income_yoy_growth_fq"))
        val profitYoyTtm = cols.num(idx("net_income_yoy_growth_ttm"))
            ?: cols.num(idx("net_income_ttm_growth"))
        val profitYoyFy = cols.num(idx("net_income_yoy_growth_fy"))
        val epsYoyFy = cols.num(idx("earnings_per_share_diluted_yoy_growth_fy"))
        val ebitdaQoqFq = cols.num(idx("operating_income_qoq_growth_fq"))
            ?: cols.num(idx("ebitda_qoq_growth_fq"))
        val ebitdaYoyFq = cols.num(idx("operating_income_yoy_growth_fq"))
            ?: cols.num(idx("ebitda_yoy_growth_fq"))
        val ebitdaYoyTtm = cols.num(idx("operating_income_yoy_growth_ttm"))
            ?: cols.num(idx("ebitda_yoy_growth_ttm"))
        val ebitdaYoyFy = cols.num(idx("operating_income_yoy_growth_fy"))
            ?: cols.num(idx("ebitda_yoy_growth_fy"))

        val roicPct = cols.num(idx("return_on_invested_capital"))
        val debtToEquity = cols.num(idx("debt_to_equity"))
        val operatingMarginPct = cols.num(idx("operating_margin_ttm"))
        val netMarginPct = cols.num(idx("net_margin_ttm"))
        val ebitdaRaw = cols.num(idx("ebitda"))
        val totalRevenue = cols.num(idx("total_revenue"))
        val beta1y = cols.num(idx("beta_1_year"))?.takeIf { it.isFinite() }
        if (beta1y != null) {
            MultiTimeframeTechnicalCalculator.putCachedBeta(symbol, beta1y)
        }
        val pegTtm = cols.num(idx("price_earnings_growth_ttm"))?.takeIf { it.isFinite() && it > 0.0 }
        if (pegTtm != null) {
            FundamentalScoreEngine.putCachedPegRatio(symbol, pegTtm)
        }
        val ebitdaMarginPct = com.example.domain.indicator.FinancialAnalysisCalculator.computeEbitdaMarginPct(
            ebitda = ebitdaRaw,
            revenue = totalRevenue
        )

        fun meanOf(vararg vals: Double?): Double? =
            vals.filterNotNull().takeIf { it.isNotEmpty() }?.average()

        val ttmGrowthPct = meanOf(revYoyTtm, profitYoyTtm, epsYoyTtm, ebitdaYoyTtm)
            ?: curatedMeta?.fundamentals?.ttmGrowthPct
            ?: 0.0
        val yoyGrowthPct = meanOf(salesYoyFy, profitYoyFy, epsYoyFy, ebitdaYoyFy)
            ?: curatedMeta?.fundamentals?.yoyGrowthPct
            ?: 0.0
        val qoqYoyGrowthPct = meanOf(salesYoyFq, profitYoyFq, epsYoyFq, ebitdaYoyFq)
            ?: curatedMeta?.fundamentals?.qoqYoyGrowthPct
            ?: 0.0
        val qoqGrowthPct = meanOf(salesQoqFq, profitQoqFq, epsQoqFq, ebitdaQoqFq)
            ?: curatedMeta?.fundamentals?.qoqGrowthPct
            ?: 0.0

        val arMark = cols.num(idx("recommendation_mark"))
        val arTotal = cols.num(idx("recommendation_total"))?.toInt() ?: 0
        if (arMark != null || arTotal > 0) {
            AnalystRatingHub.fromTradingViewBatch(
                symbol = symbol,
                mark = arMark,
                strongBuy = cols.num(idx("recommendation_buy"))?.toInt() ?: 0,
                buy = cols.num(idx("recommendation_over"))?.toInt() ?: 0,
                hold = cols.num(idx("recommendation_hold"))?.toInt() ?: 0,
                sell = cols.num(idx("recommendation_under"))?.toInt() ?: 0,
                strongSell = cols.num(idx("recommendation_sell"))?.toInt() ?: 0,
                total = arTotal,
                fetchedAtMillis = nowMillis
            )?.let { snap ->
                AnalystRatingHub.stage(snap)
            }
        }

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
            rsi14 = cols.num(idx("RSI")) ?: 50.0,
            macdLine = cols.num(idx("MACD.macd")) ?: 0.0,
            macdSignal = cols.num(idx("MACD.signal")) ?: 0.0,
            vwap = cols.num(idx("VWAP")) ?: ((dayHigh + dayLow + lastPrice) / 3.0),
            ema20 = cols.num(idx("EMA20")) ?: lastPrice,
            ema50 = cols.num(idx("EMA50")) ?: lastPrice,
            peRatio = peRatio,
            roePct = roePct,
            qoqGrowthPct = qoqGrowthPct,
            qoqYoyGrowthPct = qoqYoyGrowthPct,
            ttmGrowthPct = ttmGrowthPct,
            yoyGrowthPct = yoyGrowthPct,
            recAllDaily = cols.num(idx("Recommend.All")),
            recAll1m = cols.num(idx("Recommend.All|1")),
            recAll5m = cols.num(idx("Recommend.All|5")),
            recAll15m = cols.num(idx("Recommend.All|15")),
            recAll30m = cols.num(idx("Recommend.All|30")),
            recAll1h = cols.num(idx("Recommend.All|60")),
            recAll1w = cols.num(idx("Recommend.All|1W")),
            activeTimeframeName = timeframe.name,
            maBitsD1 = encodeScannerMaBitmask(cols, tfOrderIndex = 0, close = lastPrice, colIndex = colIndex),
            maBits5m = encodeScannerMaBitmask(cols, tfOrderIndex = 1, close = lastPrice, colIndex = colIndex),
            maBits15m = encodeScannerMaBitmask(cols, tfOrderIndex = 2, close = lastPrice, colIndex = colIndex),
            maBits30m = encodeScannerMaBitmask(cols, tfOrderIndex = 3, close = lastPrice, colIndex = colIndex),
            maBits1h = encodeScannerMaBitmask(cols, tfOrderIndex = 4, close = lastPrice, colIndex = colIndex),
            maBitsW1 = encodeScannerMaBitmask(cols, tfOrderIndex = 5, close = lastPrice, colIndex = colIndex),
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
            perf1wPct = cols.num(idx("Perf.W")),
            perf1mPct = cols.num(idx("Perf.1M")),
            perf3mPct = cols.num(idx("Perf.3M")),
            perf6mPct = cols.num(idx("Perf.6M")),
            perf1yPct = cols.num(idx("Perf.Y")),
            perf3yPct = cols.num(idx("Perf.3Y")),
            perf5yPct = cols.num(idx("Perf.5Y")),
            eps = peRatio.takeIf { it.isFinite() && it > 0.0 && it < 1000.0 }?.let { lastPrice / it },
            sharesOutstanding = marketCapBasic?.takeIf { it.isFinite() && it > 0.0 && lastPrice > 0.0 }?.let { it / lastPrice }
        )
    }

    private fun encodeScannerMaBitmask(
        cols: List<Any?>,
        tfOrderIndex: Int,
        close: Double,
        colIndex: Map<String, Int> = emptyMap()
    ): Long {
        val count = ScannerColumns.maPeriods.size
        val suffix = ScannerColumns.maTimeframeSuffixes.getOrNull(tfOrderIndex) ?: return 0L
        if (colIndex.isNotEmpty()) {
            val emas = ScannerColumns.maPeriods.map { p -> cols.num(colIndex["EMA$p$suffix"] ?: -1) }
            val smas = ScannerColumns.maPeriods.map { p -> cols.num(colIndex["SMA$p$suffix"] ?: -1) }
            if (emas.all { it == null } && smas.all { it == null }) return 0L
            return MovingAverageBitmask.encode(close = close, emas = emas, smas = smas)
        }
        val start = ScannerColumns.maBlockStart(tfOrderIndex)
        if (cols.size < start + count * 2) return 0L
        val emas = List(count) { i -> cols.num(start + i) }
        val smas = List(count) { i -> cols.num(start + count + i) }
        return MovingAverageBitmask.encode(close = close, emas = emas, smas = smas)
    }

    private suspend fun refreshViaYahooFallback(
        timeframe: ChartTimeframe,
        semaphore: Semaphore,
        now: Long,
        existingMap: Map<String, StockSnapshotEntity> = emptyMap()
    ): Int {
        val resolvedExistingMap = existingMap.ifEmpty { loadExistingBySymbol() }
        val dailyRefreshThresholdMillis = 5L * 60L * 1000L
        var totalLoaded = 0
        val accumulatedEntities = mutableListOf<StockSnapshotEntity>()

        for (batch in MarketUniverse.stocks.chunked(16)) {
            val batchEntities = coroutineScope {
                batch.map { spec ->
                    async {
                        semaphore.withPermit {
                            val reqNow = System.currentTimeMillis()
                            val existing = resolvedExistingMap[spec.symbol]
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
            val distinct = accumulatedEntities.distinctBy { it.symbol }
            distinct.chunked(250).forEach { batch ->
                runCatching { dao.upsertStocks(batch) }
            }
            distinct.forEach { entitiesBySymbolCache[it.symbol] = it }
            entitiesCacheHydrated = true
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
        needsDailyOrHigher: Boolean,
        needsDeepHistory: Boolean = false
    ) = withContext(Dispatchers.IO) {
        if (symbols.isEmpty() || (!needsIntraday && !needsDailyOrHigher)) return@withContext
        val nowMillis = System.currentTimeMillis()
        val nowSec = nowMillis / 1000L
        val existingBySymbol = try {
            loadExistingBySymbol()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w("MarketRepository", "Unable to read stocks for OHLC hydration: ${t.message}")
            return@withContext
        }

        val todayIstDay = com.example.util.MarketHoursUtil.istEpochDay(nowSec)
        val marketOpenNow = com.example.util.MarketHoursUtil.isIndianMarketOpen(nowMillis)
        val intradayBucketSec = 5L * 60L

        // Hydrate ALL active pool symbols in waves of 10, skipping symbols already hydrated today (1D)
        // or within the current 5m bar (intraday). Never reuse dailySyncedMillis for intraday freshness.
        val workList = symbols.distinct().mapNotNull { sym ->
            val entity = existingBySymbol[sym] ?: return@mapNotNull null
            val existing5m = if (needsIntraday && entity.intradayCandlesJson.length > 4) {
                runCatching { decodeCandles(entity.intradayCandlesJson) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val last5mSec = existing5m.lastOrNull()?.timestampSec ?: 0L
            val last5mDay = if (last5mSec > 0L) com.example.util.MarketHoursUtil.istEpochDay(last5mSec) else -1L
            val is5mFresh = existing5m.size >= 15 && when {
                !marketOpenNow -> last5mDay >= com.example.util.MarketHoursUtil.istEpochDay(
                    DataFreshnessPolicy.latestPassedDailyCloseMillis(nowMillis) / 1000L
                )
                else -> {
                    val last5mBucket = last5mSec / intradayBucketSec
                    val nowBucket = nowSec / intradayBucketSec
                    last5mDay == todayIstDay && last5mBucket >= nowBucket &&
                        !DataFreshnessPolicy.shouldFetch(
                            symbol = entity.symbol,
                            tier = DataTier.TIER_2_INTRADAY,
                            nowMillis = nowMillis
                        )
                }
            }
            val need5m = needsIntraday && !is5mFresh

            val existing1d = if (needsDailyOrHigher && entity.dailyCandlesJson.length > 4) {
                runCatching { decodeCandles(entity.dailyCandlesJson) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val last1dSec = existing1d.lastOrNull()?.timestampSec ?: 0L
            val is1dFresh = existing1d.size >= 200 &&
                last1dSec > 0L &&
                !DataFreshnessPolicy.shouldFetch(
                    symbol = entity.symbol,
                    tier = DataTier.TIER_3_DAILY,
                    nowMillis = nowMillis,
                    lastFetchedOverride = DataFreshnessPolicy.getLastFetchedMillis(entity.symbol, DataTier.TIER_3_DAILY)
                        .takeIf { it > 0L }
                )
            val need1d = needsDailyOrHigher && !is1dFresh

            if (!need5m && !need1d) null else Triple(entity, need5m to existing5m, need1d to existing1d)
        }
        if (workList.isEmpty()) return@withContext

        val semaphore = Semaphore(10)
        val waves = workList.chunked(10)
        for (chunk in waves) {
            val updatedBatch = try {
                coroutineScope {
                    chunk.map { (entity, intradayPair, dailyPair) ->
                        val (fetch5m, existing5m) = intradayPair
                        val (fetch1d, existing1d) = dailyPair
                        async {
                            semaphore.withPermit {
                                try {
                                    val reqNow = System.currentTimeMillis()
                                    val d5m = if (fetch5m) {
                                        val range5m = CandleMergeUtil.selectIntradayRange(
                                            existingCount = existing5m.size,
                                            lastTimestampSec = existing5m.lastOrNull()?.timestampSec ?: 0L,
                                            nowSec = reqNow / 1000L
                                        )
                                        async {
                                            fetchChartWithFallback(
                                                symbol = entity.symbol,
                                                interval = "5m",
                                                range = range5m
                                            )?.let(::extractCandles).orEmpty()
                                        }
                                    } else null
                                    val d1d = if (fetch1d) {
                                        val range1d = CandleMergeUtil.selectDailyRange(
                                            existingCount = existing1d.size,
                                            lastTimestampSec = existing1d.lastOrNull()?.timestampSec ?: 0L,
                                            needsDeepHistory = needsDeepHistory,
                                            nowSec = reqNow / 1000L
                                        )
                                        async {
                                            fetchChartWithFallback(
                                                symbol = entity.symbol,
                                                interval = "1d",
                                                range = range1d
                                            )?.let(::extractCandles).orEmpty()
                                        }
                                    } else null

                                    val bars5m = d5m?.await().orEmpty()
                                    val bars1d = d1d?.await().orEmpty()
                                    if (bars5m.isEmpty() && bars1d.isEmpty()) return@withPermit null

                                    val merged5m = if (bars5m.isNotEmpty()) {
                                        CandleMergeUtil.mergeIncremental(existing5m, bars5m, maxBars = 375)
                                    } else existing5m
                                    val merged1d = if (bars1d.isNotEmpty()) {
                                        CandleMergeUtil.mergeIncremental(existing1d, bars1d, maxBars = 260)
                                    } else existing1d

                                    if (bars5m.isNotEmpty()) {
                                        DataFreshnessPolicy.markFetched(entity.symbol, DataTier.TIER_2_INTRADAY, reqNow)
                                    }
                                    if (bars1d.isNotEmpty()) {
                                        DataFreshnessPolicy.markFetched(entity.symbol, DataTier.TIER_3_DAILY, reqNow)
                                    }

                                    entity.copy(
                                        intradayCandlesJson = if (bars5m.isNotEmpty()) {
                                            encodeCompactCandles(merged5m)
                                        } else {
                                            entity.intradayCandlesJson
                                        },
                                        dailyCandlesJson = if (bars1d.isNotEmpty()) {
                                            encodeCompactCandles(merged1d)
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
                    updatedBatch.forEach { entitiesBySymbolCache[it.symbol] = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w("MarketRepository", "OHLC batch upsert failed: ${t.message}")
                    break
                }
            }
        }
    }

    /**
     * Batched, bounded-concurrency (max 6) 1m intraday OHLCV fetcher for stock detail or explicit
     * on-demand requests. Caps at 20 symbols per pass in waves of 6 and merges incrementally.
     */
    suspend fun hydrate1mCandlesBatch(symbols: List<String>) = withContext(Dispatchers.IO) {
        if (symbols.isEmpty()) return@withContext
        val nowMillis = System.currentTimeMillis()
        val staleMillis = if (com.example.util.MarketHoursUtil.isIndianMarketOpen()) 60_000L else 300_000L
        val existingBySymbol = try {
            loadExistingBySymbol()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w("MarketRepository", "Unable to read stocks for 1m hydration: ${t.message}")
            return@withContext
        }

        val workList = symbols.distinct().take(20).mapNotNull { sym ->
            val entity = existingBySymbol[sym] ?: return@mapNotNull null
            val cached = candles1mCache[sym]
            if (cached != null && cached.second.isNotEmpty() && (nowMillis - cached.first) <= staleMillis) {
                null
            } else {
                entity
            }
        }
        if (workList.isEmpty()) return@withContext

        val semaphore = Semaphore(6)
        val waves = workList.chunked(6)

        for (chunk in waves) {
            val updatedBatch = try {
                coroutineScope {
                    chunk.map { entity ->
                        async {
                            semaphore.withPermit {
                                try {
                                    val reqNow = System.currentTimeMillis()
                                    val existingBars = candles1mCache[entity.symbol]?.second.orEmpty()
                                    val bars1m = fetchChartWithFallback(
                                        symbol = entity.symbol,
                                        interval = "1m",
                                        range = "1d"
                                    )?.let(::extractCandles).orEmpty()
                                    if (bars1m.isEmpty()) return@withPermit null
                                    val trimmed = CandleMergeUtil.mergeIncremental(existingBars, bars1m, maxBars = 390)
                                    if (candles1mCache.size > 200) {
                                        val oldestKey = candles1mCache.entries.minByOrNull { it.value.first }?.key
                                        if (oldestKey != null) candles1mCache.remove(oldestKey)
                                    }
                                    candles1mCache[entity.symbol] = reqNow to trimmed
                                    val rec1m = withContext(Dispatchers.Default) {
                                        MultiTimeframeTechnicalCalculator.evaluateRecommendAllFast(
                                            rawCandles = trimmed,
                                            lastPrice = entity.lastPrice.takeIf { it > 0.0 } ?: trimmed.last().close,
                                            includeVwap = true,
                                            symbol = entity.symbol,
                                            timeframeLabel = "1m"
                                        )
                                    }
                                    entity.copy(
                                        recAll1m = rec1m,
                                        lastUpdatedMillis = maxOf(entity.lastUpdatedMillis, reqNow)
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (t: Throwable) {
                                    Log.w("MarketRepository", "1m OHLC fetch failed for ${entity.symbol}: ${t.message}")
                                    null
                                }
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w("MarketRepository", "1m hydration chunk aborted: ${t.message}")
                break
            }
            if (updatedBatch.isNotEmpty()) {
                try {
                    synchronized(cacheLock) {
                        updatedBatch.forEach { domainCache.remove(it.symbol) }
                    }
                    dao.upsertStocks(updatedBatch)
                    updatedBatch.forEach { entitiesBySymbolCache[it.symbol] = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.w("MarketRepository", "1m batch upsert failed: ${t.message}")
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

    private fun currentIstDateKey(nowMillis: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance(com.example.util.MarketHoursUtil.IST_TIME_ZONE).apply {
            timeInMillis = nowMillis
        }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(java.util.Calendar.YEAR),
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH)
        )
    }

    /**
     * Reads already-cached `1D` candles strictly from RAM / Room (`cached_chart_candles` and
     * `stock_snapshots.dailyCandlesJson`) with ZERO network requests, for Daily/Weekly S/R overlays.
     */
    suspend fun getCachedDailyCandlesForSr(symbol: String): List<OhlcCandle> = withContext(Dispatchers.IO) {
        val candidatePeriodKeys = listOf(
            ChartPeriodTimeframe.Y1.name,
            ChartPeriodTimeframe.M6.name,
            ChartPeriodTimeframe.M3.name,
            ChartPeriodTimeframe.Y5.name,
            "${ChartPeriodTimeframe.Y1.name}__${ChartCandleInterval.D1.name}",
            "${ChartPeriodTimeframe.M3.name}__${ChartCandleInterval.D1.name}"
        )
        for (pk in candidatePeriodKeys) {
            val mem = synchronized(chartCacheLock) { chartPeriodCache["$symbol|$pk"] }
            if (mem != null && mem.candles.size >= 5) return@withContext mem.candles
        }
        val cacheDao = offlineCacheDao
        if (cacheDao != null) {
            for (pk in candidatePeriodKeys) {
                val entity = runCatching { cacheDao.getChartCandles(symbol, pk) }.getOrNull() ?: continue
                val decoded = runCatching { decodeCandles(entity.candlesCompact) }.getOrNull().orEmpty()
                if (decoded.size >= 5) return@withContext decoded
            }
        }
        val snap = entitiesBySymbolCache[symbol] ?: runCatching { dao.getStocksBySymbols(listOf(symbol)).firstOrNull() }.getOrNull()
        val snapDaily = snap?.dailyCandlesJson?.takeIf { it.length > 4 }?.let { raw ->
            runCatching { decodeCandles(raw) }.getOrNull().orEmpty()
        }.orEmpty()
        if (snapDaily.size >= 5) return@withContext snapDaily
        emptyList()
    }

    /**
     * Hydrates [UnifiedVolumeGainerEngine] for the given symbols strictly from in-memory caches
     * and Room (`cached_chart_candles` + `stock_snapshots`). Performs ZERO network calls.
     */
    suspend fun hydrateUvgeFromCachedCandles(symbols: List<String>) = withContext(Dispatchers.IO) {
        val cleanSymbols = symbols
            .asSequence()
            .map { it.trim().uppercase(java.util.Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(40)
            .toList()
        if (cleanSymbols.isEmpty()) return@withContext

        val cacheDao = offlineCacheDao
        val missingSnaps = cleanSymbols.filter { !entitiesBySymbolCache.containsKey(it) }
        val dbSnapsBySymbol = if (missingSnaps.isNotEmpty()) {
            runCatching { dao.getStocksBySymbols(missingSnaps) }.getOrNull().orEmpty()
                .associateBy { it.symbol.trim().uppercase(java.util.Locale.US) }
        } else {
            emptyMap()
        }

        for (sym in cleanSymbols) {
            val snap = entitiesBySymbolCache[sym] ?: dbSnapsBySymbol[sym]
            val liveVol = snap?.volume ?: 0L
            var refTs = snap?.lastUpdatedMillis ?: 0L

            var bars1m: List<OhlcCandle> = candles1mCache[sym]?.second.orEmpty()
            var bars5m: List<OhlcCandle> = emptyList()
            var dailyBars: List<OhlcCandle> = emptyList()
            var bars10m: List<OhlcCandle> = emptyList()
            var bars15m: List<OhlcCandle> = emptyList()
            var bars30m: List<OhlcCandle> = emptyList()
            var bars1h: List<OhlcCandle> = emptyList()
            var barsW1: List<OhlcCandle> = emptyList()

            fun ingest(periodKey: String, candles: List<OhlcCandle>, tsMillis: Long) {
                if (candles.size < 2) return
                if (tsMillis > refTs) refTs = tsMillis
                when {
                    periodKey.endsWith("__M1") -> {
                        if (candles.size > bars1m.size) bars1m = candles
                    }
                    periodKey == ChartPeriodTimeframe.D1.name || periodKey.endsWith("__M5") -> {
                        if (candles.size > bars5m.size) bars5m = candles
                    }
                    periodKey.endsWith("__M10") -> {
                        if (candles.size > bars10m.size) bars10m = candles
                    }
                    periodKey == ChartPeriodTimeframe.W1.name || periodKey.endsWith("__M15") -> {
                        if (candles.size > bars15m.size) bars15m = candles
                    }
                    periodKey.endsWith("__M30") -> {
                        if (candles.size > bars30m.size) bars30m = candles
                    }
                    periodKey == ChartPeriodTimeframe.M1.name || periodKey.endsWith("__H1") -> {
                        if (candles.size > bars1h.size) bars1h = candles
                    }
                    periodKey == ChartPeriodTimeframe.Y1.name ||
                        periodKey == ChartPeriodTimeframe.M6.name ||
                        periodKey == ChartPeriodTimeframe.M3.name ||
                        periodKey.endsWith("__D1") -> {
                        if (candles.size > dailyBars.size) dailyBars = candles
                    }
                    periodKey == ChartPeriodTimeframe.Y5.name || periodKey.endsWith("__W1") -> {
                        if (candles.size > barsW1.size) barsW1 = candles
                    }
                }
            }

            // 1. In-memory chart period cache
            val prefix = "$sym|"
            val memEntries = synchronized(chartCacheLock) {
                chartPeriodCache.entries
                    .filter { it.key.startsWith(prefix) && it.value.candles.size >= 2 }
                    .map { Triple(it.key.removePrefix(prefix), it.value.candles, it.value.fetchedAtMillis) }
            }
            for ((pk, candles, ts) in memEntries) {
                ingest(pk, candles, ts)
            }

            // 2. Room cached_chart_candles
            if (cacheDao != null) {
                val roomEntries = runCatching { cacheDao.getAllChartCandlesForSymbol(sym) }.getOrNull().orEmpty()
                for (entry in roomEntries) {
                    val decoded = runCatching { decodeCandles(entry.candlesCompact) }.getOrNull().orEmpty()
                    ingest(entry.periodKey, decoded, entry.syncedAtMillis)
                }
            }

            // 3. Snapshot inline candle blobs (fallback with gap classification to avoid mixing daily & intraday)
            if (snap != null) {
                if (bars5m.size < 2 && snap.intradayCandlesJson.length > 4) {
                    val decoded = runCatching { decodeCandles(snap.intradayCandlesJson) }.getOrNull().orEmpty()
                    if (decoded.size >= 2) bars5m = decoded
                }
                if (snap.candlesJson.length > 4) {
                    val decoded = runCatching { decodeCandles(snap.candlesJson) }.getOrNull().orEmpty()
                    if (decoded.size >= 2) {
                        val medianGapSec = if (decoded.size >= 3) {
                            decoded.zipWithNext { a, b -> (b.timestampSec - a.timestampSec).coerceAtLeast(0L) }
                                .filter { it > 0L }
                                .sorted()
                                .let { gaps -> if (gaps.isEmpty()) 0L else gaps[gaps.size / 2] }
                        } else 0L
                        when {
                            medianGapSec in 1L..90L && decoded.size > bars1m.size -> bars1m = decoded
                            medianGapSec in 91L..450L && decoded.size > bars5m.size -> bars5m = decoded
                            medianGapSec in 451L..750L && decoded.size > bars10m.size -> bars10m = decoded
                            medianGapSec in 751L..1200L && decoded.size > bars15m.size -> bars15m = decoded
                            medianGapSec in 1201L..2400L && decoded.size > bars30m.size -> bars30m = decoded
                            medianGapSec in 2401L..7200L && decoded.size > bars1h.size -> bars1h = decoded
                            medianGapSec > 7200L && decoded.size > dailyBars.size -> dailyBars = decoded
                        }
                    }
                }
                if (dailyBars.size < 2 && snap.dailyCandlesJson.length > 4) {
                    val decoded = runCatching { decodeCandles(snap.dailyCandlesJson) }.getOrNull().orEmpty()
                    if (decoded.size >= 2) dailyBars = decoded
                }
            }

            val effectiveRefTs = if (refTs > 0L) refTs else System.currentTimeMillis()
            if (bars1m.size >= 2 || bars5m.size >= 2 || dailyBars.size >= 2) {
                UnifiedVolumeGainerEngine.updateFromMultiTimeframeCandles(
                    symbol = sym,
                    bars1m = bars1m,
                    bars5m = bars5m,
                    dailyBars = dailyBars,
                    liveVolume = liveVol,
                    referenceTimeMillis = effectiveRefTs
                )
                MasterVolumeGainerHub.updateFromMultiTimeframeCandles(
                    symbol = sym,
                    bars1m = bars1m,
                    bars5m = bars5m,
                    dailyBars = dailyBars,
                    referenceTimeMillis = effectiveRefTs
                )
            }
            if (bars10m.size >= 2) {
                UnifiedVolumeGainerEngine.updateForCandles(sym, VgTimeframe.M10, bars10m, liveVol, effectiveRefTs)
                MasterVolumeGainerHub.updateFromCandles(sym, com.example.domain.indicator.MvgTimeframe.M10, bars10m, effectiveRefTs)
            }
            if (bars15m.size >= 2) {
                UnifiedVolumeGainerEngine.updateForCandles(sym, VgTimeframe.M15, bars15m, liveVol, effectiveRefTs)
                MasterVolumeGainerHub.updateFromCandles(sym, com.example.domain.indicator.MvgTimeframe.M15, bars15m, effectiveRefTs)
            }
            if (bars30m.size >= 2) {
                UnifiedVolumeGainerEngine.updateForCandles(sym, VgTimeframe.M30, bars30m, liveVol, effectiveRefTs)
                MasterVolumeGainerHub.updateFromCandles(sym, com.example.domain.indicator.MvgTimeframe.M30, bars30m, effectiveRefTs)
            }
            if (bars1h.size >= 2) {
                UnifiedVolumeGainerEngine.updateForCandles(sym, VgTimeframe.H1, bars1h, liveVol, effectiveRefTs)
                MasterVolumeGainerHub.updateFromCandles(sym, com.example.domain.indicator.MvgTimeframe.H1, bars1h, effectiveRefTs)
            }
            if (barsW1.size >= 2) {
                UnifiedVolumeGainerEngine.updateForCandles(sym, VgTimeframe.W1, barsW1, liveVol, effectiveRefTs)
                MasterVolumeGainerHub.updateFromCandles(sym, com.example.domain.indicator.MvgTimeframe.W1, barsW1, effectiveRefTs)
            }
        }
    }

    suspend fun fetchChartForPeriod(
        symbol: String,
        period: ChartPeriodTimeframe,
        forceRefresh: Boolean = false
    ): Result<PeriodChartData> = withContext(Dispatchers.IO) {
        val key = "$symbol|${period.name}"
        val now = System.currentTimeMillis()
        val ttl = chartTtlMillis(period)
        val todayKey = currentIstDateKey(now)
        val fetchedToday5m = period == ChartPeriodTimeframe.D1 && session5mFetchedDateBySymbol[symbol] == todayKey

        val mem = synchronized(chartCacheLock) { chartPeriodCache[key] }
        if (!forceRefresh && mem != null && mem.candles.isNotEmpty() &&
            (fetchedToday5m || (now - mem.fetchedAtMillis) <= ttl)
        ) {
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
                if (period == ChartPeriodTimeframe.D1 && data.candles.isNotEmpty()) {
                    session5mFetchedDateBySymbol[symbol] = todayKey
                }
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
        val ttl = when {
            interval == ChartCandleInterval.M1 -> 180_000L
            interval.isIntraday -> 300_000L
            else -> 1_800_000L
        }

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

        // Single-fetch + local resampling for 1D chart intervals (5m, 10m, 15m, 30m):
        // Reuse the single cached 5m (range=5d) series and resample locally in RAM with zero extra HTTP calls.
        val isD1IntradayBand = period == ChartPeriodTimeframe.D1 &&
            (interval == ChartCandleInterval.M5 ||
                interval == ChartCandleInterval.M10 ||
                interval == ChartCandleInterval.M15 ||
                interval == ChartCandleInterval.M30)
        if (isD1IntradayBand) {
            val base5mResult = fetchChartForPeriod(
                symbol = symbol,
                period = ChartPeriodTimeframe.D1,
                forceRefresh = forceRefresh && interval == ChartCandleInterval.M5
            )
            if (base5mResult.isSuccess) {
                val base = base5mResult.getOrThrow()
                val resampledCandles = if (interval == ChartCandleInterval.M5) {
                    base.candles
                } else {
                    TechnicalIndicators.resampleIntradayCandles(base.candles, interval.bucketSeconds)
                }
                if (resampledCandles.isNotEmpty()) {
                    val derived = base.copy(candles = resampledCandles)
                    synchronized(chartCacheLock) { chartPeriodCache[key] = derived }
                    return@withContext Result.success(derived)
                }
            }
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
                val rawData = networkResult.getOrThrow()
                val data = if (
                    (interval == ChartCandleInterval.M10 ||
                        interval == ChartCandleInterval.M15 ||
                        interval == ChartCandleInterval.M30) &&
                    rawData.candles.isNotEmpty()
                ) {
                    rawData.copy(
                        candles = TechnicalIndicators.resampleIntradayCandles(rawData.candles, interval.bucketSeconds)
                    )
                } else {
                    rawData
                }
                if (interval == ChartCandleInterval.M1 && data.candles.isNotEmpty()) {
                    candles1mCache[symbol] = now to data.candles.takeLast(390)
                }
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
            val ttl = when {
                interval == ChartCandleInterval.M1 -> 60_000L
                interval.isIntraday -> 120_000L
                else -> 900_000L
            }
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

        val semaphore = Semaphore(6)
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
                        res.getOrNull()?.let { rawData ->
                            val data = if (interval == ChartCandleInterval.M10 && rawData.candles.isNotEmpty()) {
                                rawData.copy(candles = TechnicalIndicators.resampleIntradayCandles(rawData.candles, 600L))
                            } else {
                                rawData
                            }
                            if (interval == ChartCandleInterval.M1 && data.candles.isNotEmpty()) {
                                candles1mCache[symbol] = System.currentTimeMillis() to data.candles.takeLast(390)
                            }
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

            if (direct.isNotEmpty()) {
                val resampled = if (timeframe == ChartTimeframe.M10) {
                    TechnicalIndicators.resampleIntradayCandles(direct, 600L)
                } else {
                    direct
                }
                if (timeframe == ChartTimeframe.M1) {
                    candles1mCache[symbol] = now to resampled.takeLast(390)
                }
                return@runCatching resampled
            }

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
                    val resampled = if (timeframe == ChartTimeframe.M10) {
                        TechnicalIndicators.resampleIntradayCandles(resolved, 600L)
                    } else {
                        resolved
                    }
                    if (timeframe == ChartTimeframe.M1) {
                        candles1mCache[symbol] = now to resampled.takeLast(390)
                    }
                    return@runCatching resampled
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
        @Suppress("UNUSED_PARAMETER") cacheBuster: Long = 0L
    ): ChartResult? {
        val primary = runCatching {
            api.getChart(
                symbol = symbol,
                interval = interval,
                range = range,
                includePrePost = false
            ).chart?.result?.firstOrNull()
        }.getOrNull()
        if (primary != null) return primary

        return runCatching {
            fallbackApi.getChart(
                symbol = symbol,
                interval = interval,
                range = range,
                includePrePost = false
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

        val compactSessionCandles = encodeCompactCandles(sessionCandles.takeLast(120))

        val intradayCandlesJson = when {
            timeframe == ChartTimeframe.M5 -> encodeCompactCandles(allCandles.takeLast(220))
            intraday5mResult != null -> encodeCompactCandles(extractCandles(intraday5mResult).takeLast(220))
            existing != null && existing.intradayCandlesJson.length > 4 &&
                !existing.intradayCandlesJson.trimStart().startsWith("[{\"") -> existing.intradayCandlesJson
            else -> encodeCompactCandles(allCandles.takeLast(220))
        }

        val (dailyCandlesJson, dailySyncedMillis) = when {
            timeframe == ChartTimeframe.D1 -> encodeCompactCandles(allCandles.takeLast(220)) to nowMillis
            dailyResult != null -> {
                val dailyList = extractCandles(dailyResult).takeLast(220)
                if (dailyList.isNotEmpty()) encodeCompactCandles(dailyList) to nowMillis
                else (existing?.dailyCandlesJson ?: "[]") to (existing?.dailySyncedMillis ?: 0L)
            }
            existing != null && existing.dailyCandlesJson.length > 4 &&
                !existing.dailyCandlesJson.trimStart().startsWith("[{\"") -> existing.dailyCandlesJson to existing.dailySyncedMillis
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
            candlesJson = compactSessionCandles,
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
                ebitdaMarginPct = entity.ebitdaMarginPct ?: cf?.ebitdaMarginPct,
                pegRatio = FundamentalScoreEngine.getCachedPegRatio(entity.symbol) ?: cf?.pegRatio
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
                // CRITICAL: NEVER copy yesterday's full-day volume (lastDaily.volume) onto a new trading day's
                // live candle! Only fall back to lastDaily.volume when replacing an already-today bar and
                // no live quote volume has arrived yet.
                val liveBarVolume = if (lastDailyIst == todayIstDay) {
                    if (volume > 0L) volume else lastDaily.volume
                } else {
                    volume.coerceAtLeast(0L)
                }
                val liveBar = OhlcCandle(
                    timestampSec = lastUpdatedMillis / 1000L,
                    open = openPrice,
                    high = max(dayHigh, lastPrice),
                    low = min(dayLow, lastPrice),
                    close = lastPrice,
                    volume = liveBarVolume
                )
                when {
                    lastDailyIst == todayIstDay -> {
                        val copy = ArrayList<OhlcCandle>(rawDaily.size)
                        for (i in 0 until rawDaily.lastIndex) copy.add(rawDaily[i])
                        copy.add(liveBar)
                        copy
                    }
                    isTradingWeekday && lastDailyIst < todayIstDay && liveBarVolume > 0L -> {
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
            val cached1mBars = candles1mCache[symbol]?.second
            if (!cached1mBars.isNullOrEmpty()) {
                cMap[ChartTimeframe.M1] = cached1mBars.takeLast(240)
            }
            if (rawIntraday5m.isNotEmpty()) {
                cMap[ChartTimeframe.M5] = rawIntraday5m.takeLast(80)
                cMap[ChartTimeframe.M10] = TechnicalIndicators.resampleIntradayCandles(rawIntraday5m.takeLast(240), 600L).takeLast(80)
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
            val activeTfForCompute = runCatching { ChartTimeframe.valueOf(activeTimeframeName) }
                .getOrDefault(ChartTimeframe.M5)
            val stockBeta = MultiTimeframeTechnicalCalculator.getCachedBeta(symbol)

            if (hasMainCandles) {
                technicals = TechnicalIndicators.compute(
                    candles = candles,
                    lastPrice = lastPrice,
                    dayHigh = dayHigh,
                    dayLow = dayLow,
                    previousClose = previousClose,
                    volumeVsWeekAvgPercent = volumeVsWeekAvgPct,
                    symbol = symbol,
                    timeframe = activeTfForCompute,
                    beta = stockBeta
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
                        volumeVsWeekAvgPercent = volumeVsWeekAvgPct,
                        symbol = symbol,
                        timeframe = tf,
                        beta = stockBeta
                    )
                    maMap[tf] = TechnicalIndicators.computeMaBitmaskFromCandles(tfBars, lastPrice)
                }
                technicalsMap = tMap
                maSignalsMap = maMap
            } else {
                // Scanner-populated stock with hydrated real Yahoo OHLC candles: preserve TradingView scanner signals
                val baseTechMap = EnumMap<ChartTimeframe, TechnicalSummary>(ChartTimeframe::class.java)
                baseTechMap.putAll(
                    TechnicalIndicators.buildScannerTechnicalSummaries(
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
                        ema50 = ema50,
                        beta = stockBeta
                    )
                )
                if (!cached1mBars.isNullOrEmpty() && cached1mBars.size >= 15) {
                    baseTechMap[ChartTimeframe.M1] = TechnicalIndicators.compute(
                        candles = cached1mBars,
                        lastPrice = lastPrice,
                        dayHigh = dayHigh,
                        dayLow = dayLow,
                        previousClose = previousClose,
                        volumeVsWeekAvgPercent = volumeVsWeekAvgPct,
                        symbol = symbol,
                        timeframe = ChartTimeframe.M1,
                        beta = stockBeta
                    )
                }
                technicalsMap = baseTechMap
                val maMap = EnumMap<ChartTimeframe, Long>(ChartTimeframe::class.java)
                maMap[ChartTimeframe.M5] = maBits5m
                maMap[ChartTimeframe.M15] = maBits15m
                maMap[ChartTimeframe.M30] = maBits30m
                maMap[ChartTimeframe.H1] = maBits1h
                maMap[ChartTimeframe.D1] = maBitsD1
                maMap[ChartTimeframe.W1] = maBitsW1
                maSignalsMap = maMap
                technicals = technicalsMap[activeTfForCompute]
                    ?: technicalsMap[ChartTimeframe.D1]
                    ?: technicalsMap.values.firstOrNull()
                    ?: TechnicalIndicators.compute(
                        candles = emptyList(),
                        lastPrice = lastPrice,
                        dayHigh = dayHigh,
                        dayLow = dayLow,
                        previousClose = previousClose,
                        volumeVsWeekAvgPercent = volumeVsWeekAvgPct,
                        symbol = symbol,
                        timeframe = activeTfForCompute,
                        beta = stockBeta
                    )
            }
        } else {
            val cached1mBars = candles1mCache[symbol]?.second
            val stockBeta = MultiTimeframeTechnicalCalculator.getCachedBeta(symbol)
            candles = emptyList()
            candlesMap = if (!cached1mBars.isNullOrEmpty()) {
                mapOf(ChartTimeframe.M1 to cached1mBars.takeLast(240))
            } else {
                emptyMap()
            }
            priceCandlesMap = emptyMap()
            oneDayAgoVol = oneDayAgoVolume.takeIf { it > 0L } ?: weekAvgVolume
            dailyWeekAvgVol = dailyWeekAvgVolume.takeIf { it > 0L } ?: weekAvgVolume
            fifteenDayAvgVol = fifteenDayAvgVolume.takeIf { it > 0L } ?: dailyWeekAvgVol
            oneMonthAvgVol = oneMonthAvgVolume.takeIf { it > 0L } ?: fifteenDayAvgVol

            val baseTechMap = EnumMap<ChartTimeframe, TechnicalSummary>(ChartTimeframe::class.java)
            baseTechMap.putAll(
                TechnicalIndicators.buildScannerTechnicalSummaries(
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
                    ema50 = ema50,
                    beta = stockBeta
                )
            )
            if (!cached1mBars.isNullOrEmpty() && cached1mBars.size >= 15) {
                baseTechMap[ChartTimeframe.M1] = TechnicalIndicators.compute(
                    candles = cached1mBars,
                    lastPrice = lastPrice,
                    dayHigh = dayHigh,
                    dayLow = dayLow,
                    previousClose = previousClose,
                    volumeVsWeekAvgPercent = volumeVsWeekAvgPct,
                    symbol = symbol,
                    timeframe = ChartTimeframe.M1,
                    beta = stockBeta
                )
            }
            technicalsMap = baseTechMap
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
                    volumeVsWeekAvgPercent = volumeVsWeekAvgPct,
                    symbol = symbol,
                    timeframe = activeTf,
                    beta = stockBeta
                )
        }

        val fundamentalSummary = FundamentalScoreEngine.calculate(meta.fundamentals).summary
        val change = lastPrice - previousClose
        val changePercent = if (previousClose != 0.0) (change / previousClose) * 100.0 else 0.0
        val baseReturnSummary = ReturnScoreCalculator.evaluate(
            return1D = changePercent,
            return1W = perf1wPct,
            return1M = perf1mPct,
            return3M = perf3mPct,
            return6M = perf6mPct,
            return1Y = perf1yPct,
            return5Y = perf5yPct,
            return3Y = perf3yPct
        )
        val dailyCandlesForReturn = priceCandlesMap[PriceIndicatorTimeframe.D1]
            ?: candlesMap[ChartTimeframe.D1]
            ?: emptyList()
        val returnSummary = if (
            dailyCandlesForReturn.size >= 2 &&
            (baseReturnSummary.return1W == null || baseReturnSummary.return1M == null ||
                baseReturnSummary.return1Y == null || baseReturnSummary.return3Y == null)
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

        val rtQuote = realTimeQuotesBySymbol[symbol.uppercase(Locale.US)]
        // Keep genuine exchange timestamp strictly separate from local fetch / Room update time.
        val resolvedExchangeTs = rtQuote?.exchangeTimestampMillis?.takeIf { it > 0L } ?: 0L
        val resolvedFetchedTs = maxOf(
            rtQuote?.fetchedAtMillis ?: 0L,
            verifiedQuotePollMillisBySymbol[symbol.uppercase(Locale.US)] ?: 0L,
            lastUpdatedMillis
        )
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
            exchangeTimestampMillis = resolvedExchangeTs,
            fetchedAtMillis = resolvedFetchedTs,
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

    /**
     * One-time startup purge removing corrupted cached live ticks and candle tail bars
     * (e.g., % change accidentally written as LTP such as `₹14.90 (+14.90%)` vs VWAP `₹659.56`).
     */
    suspend fun purgeCorruptedCachedTicksAndCandlesIfNeeded(
        prefsRepository: com.example.data.local.UserPreferencesRepository
    ): Int = withContext(Dispatchers.IO) {
        if (prefsRepository.isCorruptedTicksPurgedV1()) return@withContext 0
        var repairedCount = 0
        val purgedSymbols = HashSet<String>()

        runCatching {
            val allStocks = dao.getAllStocksOnce()
            val repairedRows = ArrayList<StockSnapshotEntity>()
            for (row in allStocks) {
                var changed = false
                var mainRaw = row.candlesJson
                var intraRaw = row.intradayCandlesJson
                var dailyRaw = row.dailyCandlesJson
                var lastCleanCandleClose: Double? = null

                fun cleanRaw(raw: String): String {
                    if (raw.length <= 4) return raw
                    val decoded = runCatching { decodeCandles(raw) }.getOrNull() ?: return raw
                    if (decoded.isEmpty()) return raw
                    val cleaned = stripCorruptedTailCandles(decoded)
                    cleaned.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }?.let { c ->
                        if (lastCleanCandleClose == null) lastCleanCandleClose = c
                    }
                    return if (cleaned !== decoded) {
                        changed = true
                        encodeCompactCandles(cleaned)
                    } else {
                        raw
                    }
                }

                intraRaw = cleanRaw(intraRaw)
                mainRaw = cleanRaw(mainRaw)
                dailyRaw = cleanRaw(dailyRaw)

                val refPrice = lastCleanCandleClose
                    ?: row.vwap.takeIf { it.isFinite() && it > 0.0 }
                    ?: row.ema20.takeIf { it.isFinite() && it > 0.0 }
                    ?: row.ema50.takeIf { it.isFinite() && it > 0.0 }

                val priceCorrupted = !row.lastPrice.isFinite() ||
                    row.lastPrice <= 0.0 ||
                    (refPrice != null && refPrice > 0.0 &&
                        kotlin.math.abs(row.lastPrice - refPrice) / refPrice > 0.35)

                val lowCorrupted = refPrice != null && refPrice > 0.0 &&
                    row.dayLow > 0.0 &&
                    kotlin.math.abs(row.dayLow - refPrice) / refPrice > 0.35 &&
                    row.dayHigh > 0.0 &&
                    kotlin.math.abs(row.dayHigh - refPrice) / refPrice <= 0.35

                if (priceCorrupted || lowCorrupted || changed) {
                    val safePrice = if (priceCorrupted && refPrice != null && refPrice > 0.0) refPrice else row.lastPrice
                    val safePrev = if (priceCorrupted && refPrice != null && refPrice > 0.0) refPrice else row.previousClose
                    val safeLow = if (priceCorrupted || lowCorrupted) {
                        if (refPrice != null && refPrice > 0.0) min(row.dayHigh.takeIf { it > 0.0 } ?: refPrice, refPrice) else row.dayLow
                    } else {
                        row.dayLow
                    }
                    val safeW52Low = if (priceCorrupted && row.week52Low > 0.0 && refPrice != null && refPrice > 0.0 &&
                        kotlin.math.abs(row.week52Low - refPrice) / refPrice > 0.50
                    ) {
                        safeLow
                    } else {
                        row.week52Low
                    }
                    repairedRows.add(
                        row.copy(
                            lastPrice = safePrice,
                            previousClose = safePrev,
                            dayLow = safeLow,
                            week52Low = safeW52Low,
                            candlesJson = mainRaw,
                            intradayCandlesJson = intraRaw,
                            dailyCandlesJson = dailyRaw,
                            dailySyncedMillis = if (priceCorrupted) 0L else row.dailySyncedMillis
                        )
                    )
                    purgedSymbols.add(row.symbol.uppercase(Locale.US))
                    repairedCount++
                }
            }
            if (repairedRows.isNotEmpty()) {
                repairedRows.chunked(250).forEach { batch ->
                    runCatching { dao.upsertStocks(batch) }
                }
            }
        }

        runCatching {
            val cacheDao = offlineCacheDao ?: return@runCatching
            val allChartRows = cacheDao.getAllChartCandlesOnce()
            for (chartRow in allChartRows) {
                val decoded = runCatching { decodeCandles(chartRow.candlesCompact) }.getOrNull() ?: continue
                val cleaned = stripCorruptedTailCandles(decoded)
                if (cleaned !== decoded || cleaned.isEmpty()) {
                    runCatching { cacheDao.deleteChartCandles(chartRow.symbol, chartRow.periodKey) }
                    purgedSymbols.add(chartRow.symbol.uppercase(Locale.US))
                    repairedCount++
                }
            }
        }

        // Purge corrupted symbols from all in-memory caches so fresh real-time quotes/candles reload
        for (sym in purgedSymbols) {
            realTimeQuotesBySymbol.remove(sym)
            fastSymbolCache.remove(sym)
            entitiesBySymbolCache.remove(sym)
            synchronized(cacheLock) {
                domainCache.remove(sym)
            }
            synchronized(chartCacheLock) {
                val prefix = "$sym|"
                chartPeriodCache.keys.removeAll { it.startsWith(prefix, ignoreCase = true) }
            }
        }
        if (purgedSymbols.isNotEmpty()) {
            Log.w(
                "MarketRepository",
                "Purged $repairedCount corrupted cached tick/candle records for symbols=${purgedSymbols.take(20)}"
            )
            entitiesCacheHydrated = false
            loadExistingBySymbol()
        }
        prefsRepository.setCorruptedTicksPurgedV1(true)
        repairedCount
    }

    fun getLatestIntradayCandle(symbol: String): OhlcCandle? {
        val clean = symbol.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return null
        val prefix = "$clean|"
        synchronized(chartCacheLock) {
            val intradayKeys = chartPeriodCache.keys.filter { key ->
                key.startsWith(prefix, ignoreCase = true) &&
                    resolveIntervalSecondsFromCacheKey(key) < 86_400L
            }
            val chosenKey = intradayKeys.firstOrNull { it.endsWith("__${ChartCandleInterval.M5.name}") }
                ?: intradayKeys.firstOrNull { it.endsWith("__${ChartCandleInterval.M15.name}") }
                ?: intradayKeys.firstOrNull()
            return chosenKey?.let { chartPeriodCache[it]?.candles?.lastOrNull() }
        }
    }

    private fun patchCachedChartsWithLiveQuote(
        symbol: String,
        livePrice: Double,
        liveVolume: Long,
        nowMillis: Long
    ) {
        if (!livePrice.isFinite() || livePrice <= 0.0) return
        val prefix = "$symbol|"
        synchronized(chartCacheLock) {
            val matchingKeys = chartPeriodCache.keys.filter { it.startsWith(prefix, ignoreCase = true) }
            for (key in matchingKeys) {
                val cached = chartPeriodCache[key] ?: continue
                if (cached.candles.isEmpty()) continue
                val bucketSec = resolveIntervalSecondsFromCacheKey(key)
                val patched = patchCandlesWithLiveQuote(
                    candles = cached.candles,
                    livePrice = livePrice,
                    liveVolume = liveVolume,
                    intervalSeconds = bucketSec,
                    nowMillis = nowMillis
                )
                if (patched !== cached.candles) {
                    chartPeriodCache[key] = cached.copy(
                        candles = patched,
                        fetchedAtMillis = max(cached.fetchedAtMillis, nowMillis),
                        isFromCache = false
                    )
                }
            }
        }
    }

    private fun resolveIntervalSecondsFromCacheKey(cacheKey: String): Long {
        val part = cacheKey.substringAfter("__", "")
        return when (part) {
            ChartCandleInterval.M1.name -> 60L
            ChartCandleInterval.M5.name -> 300L
            ChartCandleInterval.M10.name -> 600L
            ChartCandleInterval.M15.name -> 900L
            ChartCandleInterval.M30.name -> 1800L
            ChartCandleInterval.H1.name -> 3600L
            ChartCandleInterval.D1.name -> 86400L
            ChartCandleInterval.W1.name -> 604800L
            else -> if (cacheKey.endsWith("|${ChartPeriodTimeframe.D1.name}")) 300L else 86400L
        }
    }

    companion object {
        @Volatile
        private var sharedInstance: MarketRepository? = null

        fun getSharedInstance(context: Context): MarketRepository {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: run {
                    val db = MarketDatabase.getInstance(context.applicationContext)
                    MarketRepository(
                        api = NetworkModule.yahooFinanceApi,
                        dao = db.stockSnapshotDao(),
                        offlineCacheDao = db.offlineCacheDao()
                    ).also { sharedInstance = it }
                }
            }
        }

        /**
         * Validates that an incoming live tick price is physically plausible and not a mis-parsed
         * `% change` column or corrupted outlier before writing it into RAM/Room/candles.
         */
        internal fun isLiveTickPriceSane(
            tickPrice: Double,
            referencePrevClose: Double,
            referenceVwap: Double? = null,
            changePct: Double? = null,
            symbolForLog: String = ""
        ): Boolean {
            if (!tickPrice.isFinite() || tickPrice <= 0.0) {
                runCatching { Log.w("MarketRepository", "Rejected non-positive tick for $symbolForLog: price=$tickPrice") }
                return false
            }
            if (changePct != null && changePct.isFinite() &&
                kotlin.math.abs(tickPrice - kotlin.math.abs(changePct)) < 0.05 &&
                referencePrevClose > 0.0 &&
                kotlin.math.abs(tickPrice - referencePrevClose) / referencePrevClose > 0.20
            ) {
                runCatching {
                    Log.w(
                        "MarketRepository",
                        "Rejected %change-as-price tick for $symbolForLog: price=$tickPrice changePct=$changePct ref=$referencePrevClose"
                    )
                }
                return false
            }
            if (referencePrevClose.isFinite() && referencePrevClose > 0.0 &&
                kotlin.math.abs(tickPrice - referencePrevClose) / referencePrevClose > 0.35
            ) {
                runCatching {
                    Log.w(
                        "MarketRepository",
                        "Rejected >35% outlier tick for $symbolForLog: price=$tickPrice prevClose=$referencePrevClose"
                    )
                }
                return false
            }
            if (referenceVwap != null && referenceVwap.isFinite() && referenceVwap > 0.0 &&
                kotlin.math.abs(tickPrice - referenceVwap) / referenceVwap > 0.45
            ) {
                runCatching {
                    Log.w(
                        "MarketRepository",
                        "Rejected >45% VWAP-outlier tick for $symbolForLog: price=$tickPrice vwap=$referenceVwap"
                    )
                }
                return false
            }
            return true
        }

        /**
         * Strips corrupted trailing candle bars (or repairs an outlier low wick) caused by prior
         * bad live tick injection (e.g., `O 663.20 H 671.85 L 14.90 C 14.90`).
         */
        internal fun stripCorruptedTailCandles(candles: List<OhlcCandle>): List<OhlcCandle> {
            if (candles.isEmpty()) return candles
            var endIdx = candles.size
            while (endIdx >= 2) {
                val last = candles[endIdx - 1]
                val prev = candles[endIdx - 2]
                val badClose = !last.close.isFinite() || last.close <= 0.0
                val badJump = prev.close.isFinite() && prev.close > 0.0 &&
                    kotlin.math.abs(last.close - prev.close) / prev.close > 0.35
                val badBarDrop = last.open.isFinite() && last.open > 0.0 &&
                    last.low.isFinite() && last.low > 0.0 &&
                    kotlin.math.abs(last.low - last.open) / last.open > 0.35 &&
                    kotlin.math.abs(last.close - last.open) / last.open > 0.35
                if (badClose || badJump || badBarDrop) {
                    endIdx--
                } else {
                    break
                }
            }
            val sliced = if (endIdx < candles.size) candles.subList(0, endIdx).toMutableList() else null
            val targetLast = (sliced?.lastOrNull() ?: candles.last())
            val anchor = min(
                targetLast.open.takeIf { it.isFinite() && it > 0.0 } ?: targetLast.close,
                targetLast.close.takeIf { it.isFinite() && it > 0.0 } ?: targetLast.open
            )
            val needsLowRepair = anchor > 0.0 && targetLast.low > 0.0 &&
                kotlin.math.abs(targetLast.low - anchor) / anchor > 0.35
            if (sliced == null && !needsLowRepair) return candles
            val result = sliced ?: candles.toMutableList()
            if (needsLowRepair && result.isNotEmpty()) {
                val last = result.last()
                result[result.lastIndex] = last.copy(low = anchor)
            }
            return result
        }

        /**
         * Delta / incremental candle update: patches ONLY the rightmost active OHLC candle
         * (or rolls over to a new bar when crossing an interval bucket boundary) from a live
         * quote tick without re-downloading full historical OHLC series.
         */
        fun patchCandlesWithLiveQuote(
            candles: List<OhlcCandle>,
            livePrice: Double,
            liveVolume: Long = 0L,
            intervalSeconds: Long = 300L,
            nowMillis: Long = System.currentTimeMillis()
        ): List<OhlcCandle> {
            if (candles.isEmpty() || !livePrice.isFinite() || livePrice <= 0.0) return candles
            val last = candles.last()
            val prevBarClose = if (candles.size >= 2) candles[candles.size - 2].close else 0.0
            val refClose = last.close.takeIf { it.isFinite() && it > 0.0 } ?: prevBarClose
            if (refClose > 0.0 && kotlin.math.abs(livePrice - refClose) / refClose > 0.35) {
                runCatching {
                    Log.w(
                        "MarketRepository",
                        "Skipped patchCandlesWithLiveQuote >35% outlier: livePrice=$livePrice refClose=$refClose"
                    )
                }
                return candles
            }
            val bucketSec = intervalSeconds.coerceAtLeast(60L)
            val nowSec = nowMillis / 1000L
            val alignedBucket = (nowSec / bucketSec) * bucketSec

            // Roll over to a fresh live bar only for intraday intervals when market is open and
            // we are strictly within the same trading session (<= 6h after last bar).
            val shouldAppendNewBar = bucketSec < 86_400L &&
                alignedBucket > last.timestampSec &&
                (alignedBucket - last.timestampSec) <= 6L * 3600L &&
                com.example.util.MarketHoursUtil.isIndianMarketOpen(nowMillis)

            if (shouldAppendNewBar) {
                val nextBar = OhlcCandle(
                    timestampSec = alignedBucket,
                    open = last.close.takeIf { it > 0.0 } ?: livePrice,
                    high = max(last.close.takeIf { it > 0.0 } ?: livePrice, livePrice),
                    low = min(last.close.takeIf { it > 0.0 } ?: livePrice, livePrice).coerceAtLeast(0.01),
                    close = livePrice,
                    volume = 0L
                )
                return if (candles.size >= 600) {
                    candles.drop(1) + nextBar
                } else {
                    candles + nextBar
                }
            }

            val updatedHigh = max(last.high, livePrice)
            val updatedLow = min(last.low, livePrice).coerceAtLeast(0.01)
            val updatedVol = if (bucketSec >= 86_400L && liveVolume > last.volume) liveVolume else last.volume
            if (last.close == livePrice && last.high == updatedHigh && last.low == updatedLow && last.volume == updatedVol) {
                return candles
            }
            val updatedLast = last.copy(
                high = updatedHigh,
                low = updatedLow,
                close = livePrice,
                volume = updatedVol
            )
            return ArrayList<OhlcCandle>(candles.size).apply {
                for (i in 0 until candles.lastIndex) {
                    add(candles[i])
                }
                add(updatedLast)
            }
        }

        private const val FULL_SCAN_INTERVAL_MS = 5L * 60L * 1000L
        private const val FULL_SCAN_VISIBLE_OPEN_INTERVAL_MS = 60_000L
        private const val FULL_SCAN_RETRY_COOLDOWN_MS = 25_000L
        private const val YAHOO_FALLBACK_COOLDOWN_MS = 60_000L
        private const val REALTIME_QUOTE_PROTECT_MS = 120_000L
        private const val REALTIME_NSE_BULK_MIN_INTERVAL_MS = 2_500L
        private const val REALTIME_PRIORITY_CACHE_TTL_MS = 2_500L
        private const val YAHOO_CRUMB_TTL_MS = 25L * 60L * 1000L
        private const val PROMOTED_FAST_LANE_TTL_MS = 5L * 60L * 1000L
        private const val FAST_LANE_MAX_SYMBOLS = 220
        private const val YAHOO_V7_BATCH_CHUNK_SIZE = 50
        private const val CANDLE_RETENTION_MAX_AGE_MS = 24L * 60L * 60L * 1000L
        private const val MAX_RETAINED_CANDLE_STOCKS = 60
        private const val MAX_RETAINED_CANDLE_BYTES = 40_000
        private const val PORTFOLIO_FAST_OPEN_TTL_MS = 6_000L
        private const val PORTFOLIO_FAST_CLOSED_TTL_MS = 30_000L
        private const val SEARCH_QUERY_CACHE_TTL_MS = 45_000L
        private const val COLD_FIRST_PAGE_SIZE = 450
        private const val WARM_FIRST_PAGE_SIZE = 900
        private const val FULL_SCAN_CHUNK_SIZE = 900
        private const val FAST_LIVE_PAGE_SIZE = 2200
        private const val PRIORITY_TOP_LIMIT = 350
        // Default NSE/BSE scan universe: Market Cap ₹1,000 Cr – ₹2,50,000 Cr (₹2.5 Lakh Cr)
        const val SCREENER_UNIVERSE_VERSION = 2
        const val DEFAULT_SCAN_MIN_MARKET_CAP_CR = 1_000L
        const val DEFAULT_SCAN_MAX_MARKET_CAP_CR = 250_000L
        private const val DEFAULT_SCAN_MIN_MARKET_CAP_INR = 10_000_000_000L
        private const val DEFAULT_SCAN_MAX_MARKET_CAP_INR = 2_500_000_000_000L

        fun isInScreenerUniverse(marketCapCr: Long): Boolean =
            marketCapCr in DEFAULT_SCAN_MIN_MARKET_CAP_CR..DEFAULT_SCAN_MAX_MARKET_CAP_CR

        fun isInScreenerUniverse(stock: IntradayStock): Boolean =
            isInScreenerUniverse(stock.metadata.marketCapCr)

        fun computeUniverseHash(stocks: List<IntradayStock>): String {
            if (stocks.isEmpty()) return ""
            val normalized = stocks.asSequence()
                .filter(::isInScreenerUniverse)
                .map { com.example.domain.indicator.ExchangeDeduplicator.normalizeTicker(it.metadata.ticker, it.metadata.symbol) }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
                .toList()
            if (normalized.isEmpty()) return ""
            return runCatching {
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                val bytes = digest.digest(
                    ("v$SCREENER_UNIVERSE_VERSION|" + normalized.joinToString(",")).toByteArray(Charsets.UTF_8)
                )
                val sb = StringBuilder(8)
                for (i in 0 until 4) {
                    val v = bytes[i].toInt() and 0xFF
                    sb.append("0123456789abcdef"[v ushr 4])
                    sb.append("0123456789abcdef"[v and 0x0F])
                }
                sb.toString()
            }.getOrDefault("")
        }
    }
}
