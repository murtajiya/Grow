package com.example.data.repository

import android.util.Log
import com.example.data.local.QualityFundamentalStock
import com.example.data.local.QualityFundamentalStockDao
import com.example.data.local.QualityStockStatus
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.CandleMergeUtil
import com.example.data.remote.DataFreshnessPolicy
import com.example.data.remote.DataTier
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.ShareholdingScoreCalculator
import com.example.domain.indicator.defaultMasterQualityScreener
import com.example.domain.indicator.toCriteria
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarginScoreRating
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.ReturnScoreRating
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerBasePool
import com.example.domain.model.ShareholdingPdfMetric
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Locale

data class MasterQualitySummary(
    val activeCount: Int = 0,
    val removedCount: Int = 0,
    val lastRefreshedDate: String = "",
    val lastEvaluatedAtMillis: Long = 0L
)

sealed class MasterQualityScanResult {
    data class Saved(val summary: MasterQualitySummary) : MasterQualityScanResult()
    data class Aborted(
        val evaluatedUniverseCount: Int,
        val totalExpectedCount: Int,
        val previousActiveCount: Int,
        val newActiveCount: Int,
        val userMessage: String
    ) : MasterQualityScanResult()
    data object SkippedUpToDate : MasterQualityScanResult()
}

/**
 * Daily cache repository for the single non-deletable [Master Quality Screener].
 *
 * - Runs automatically once per trading day (before 09:15 IST or on first launch when
 *   `lastMasterScanDate != todayIst`), respecting [DataFreshnessPolicy] (Tier 3/4).
 * - Supports manual runs via [runAndSaveQualityList].
 * - Saves every passing stock and ALL static/fundamental metrics into Room table
 *   `quality_fundamental_stocks`, marking previously `ACTIVE` stocks that now fail as `REMOVED`.
 * - Supplies cached fundamental metrics directly to Stage 2 custom screeners via
 *   [overlayCachedFundamentals] so live market hours only refresh Tier 1 price/volume fields.
 */
class MasterQualityRepository(
    private val dao: QualityFundamentalStockDao,
    private val prefsRepository: UserPreferencesRepository
) {
    private val scanMutex = Mutex()

    suspend fun backfillMissingGrowthCells(
        liveStocks: List<IntradayStock>,
        allowNetwork: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): Int = FundamentalGrowthBackfillEngine.backfillMissingGrowthCells(
        dao = dao,
        liveStocks = liveStocks,
        allowNetwork = allowNetwork,
        nowMillis = nowMillis
    )

    fun getDao(): QualityFundamentalStockDao = dao

    suspend fun backfillMissingReturn3Y(
        liveStocks: List<IntradayStock>,
        snapshotDao: com.example.data.local.StockSnapshotDao? = null,
        offlineCacheDao: com.example.data.local.OfflineCacheDao? = null,
        allowNetwork: Boolean = true,
        nowMillis: Long = System.currentTimeMillis(),
        onPersistedSnapshotPerf3Y: ((symbol: String, perf3Y: Double) -> Unit)? = null
    ): Int = Return3YBackfillEngine.backfillMissingReturn3Y(
        dao = dao,
        snapshotDao = snapshotDao,
        offlineCacheDao = offlineCacheDao,
        liveStocks = liveStocks,
        allowNetwork = allowNetwork,
        nowMillis = nowMillis,
        onPersistedSnapshotPerf3Y = onPersistedSnapshotPerf3Y
    )

    fun observeAll(): Flow<List<QualityFundamentalStock>> = dao.observeAll()

    fun observeActive(): Flow<List<QualityFundamentalStock>> = dao.observeActive()

    fun observeActiveBySymbol(): Flow<Map<String, QualityFundamentalStock>> = dao.observeActive()
        .map { rows ->
            val map = HashMap<String, QualityFundamentalStock>(rows.size * 2)
            for (row in rows) {
                map[normalizeSymbol(row.symbol)] = row
            }
            map
        }

    fun observeActiveSymbols(): Flow<Set<String>> = dao.observeActiveSymbols()
        .map { list -> list.mapTo(HashSet(list.size * 2)) { normalizeSymbol(it) } }

    fun observeSummary(): Flow<MasterQualitySummary> = dao.observeAll()
        .map { rows ->
            MasterQualitySummary(
                activeCount = rows.count { it.status == QualityStockStatus.ACTIVE },
                removedCount = rows.count { it.status == QualityStockStatus.REMOVED },
                lastRefreshedDate = rows.maxOfOrNull { it.lastRefreshedDate }.orEmpty(),
                lastEvaluatedAtMillis = rows.maxOfOrNull { it.evaluatedAtMillis } ?: 0L
            )
        }

    suspend fun getAllStocks(): List<QualityFundamentalStock> = withContext(Dispatchers.IO) {
        dao.getAll()
    }

    suspend fun getActiveBySymbolMap(): Map<String, QualityFundamentalStock> = withContext(Dispatchers.IO) {
        val rows = dao.getActive()
        HashMap<String, QualityFundamentalStock>(rows.size * 2).apply {
            for (row in rows) {
                put(normalizeSymbol(row.symbol), row)
            }
        }
    }

    suspend fun getBySymbolsMap(symbols: Collection<String>): Map<String, QualityFundamentalStock> = withContext(Dispatchers.IO) {
        if (symbols.isEmpty()) return@withContext emptyMap()
        val normalized = symbols.map { normalizeSymbol(it) }.filter { it.isNotEmpty() }.distinct()
        val map = HashMap<String, QualityFundamentalStock>(normalized.size * 2)
        normalized.chunked(500).forEach { batch ->
            for (row in dao.getBySymbols(batch)) {
                map[normalizeSymbol(row.symbol)] = row
            }
        }
        map
    }

    suspend fun getActiveSymbolsSet(): Set<String> = withContext(Dispatchers.IO) {
        dao.getActiveSymbols().mapTo(HashSet()) { normalizeSymbol(it) }
    }

    suspend fun getLastScanMeta(): Pair<String, Long> = withContext(Dispatchers.IO) {
        val date = runCatching { prefsRepository.getLastMasterScanDate() }.getOrDefault("")
        val prefTs = runCatching { prefsRepository.getLastMasterScanUpdatedAt() }.getOrDefault(0L)
        if (prefTs > 0L) {
            return@withContext date to prefTs
        }
        val rows = runCatching { dao.getAll() }.getOrDefault(emptyList())
        val maxTs = rows.maxOfOrNull { it.evaluatedAtMillis } ?: 0L
        val resolvedDate = date.ifBlank { rows.maxOfOrNull { it.lastRefreshedDate }.orEmpty() }
        resolvedDate to maxTs
    }

    /**
     * Applies a remote `users/{uid}/master_quality/latest` activeSymbols list to local Room
     * when [remoteUpdatedAtMillis] is newer than the local scan timestamp (Last-Write-Wins).
     * Returns the updated [MasterQualitySummary], or `null` if skipped as stale/duplicate.
     */
    suspend fun applyRemoteActiveSymbols(
        scanDate: String,
        activeSymbols: List<String>,
        remoteUpdatedAtMillis: Long,
        universeStocks: List<IntradayStock>,
        forceApplyIfDifferent: Boolean = false
    ): MasterQualitySummary? = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            val cleanRemoteList = activeSymbols
                .map { normalizeSymbol(it) }
                .filter { it.isNotEmpty() }
                .distinct()
            if (cleanRemoteList.isEmpty()) return@withLock null

            val (_, localUpdatedAt) = run {
                val prefTs = runCatching { prefsRepository.getLastMasterScanUpdatedAt() }.getOrDefault(0L)
                if (prefTs > 0L) "" to prefTs
                else {
                    val existingMax = runCatching { dao.getAll().maxOfOrNull { it.evaluatedAtMillis } ?: 0L }.getOrDefault(0L)
                    "" to existingMax
                }
            }
            val remoteTickerSet = cleanRemoteList.mapTo(HashSet(cleanRemoteList.size * 2)) { it.substringBefore('.') }
            val existingRows = runCatching { dao.getAll() }.getOrDefault(emptyList())
            val localActiveTickers = existingRows
                .filter { it.status == QualityStockStatus.ACTIVE }
                .mapTo(HashSet()) { normalizeSymbol(it.symbol).substringBefore('.') }

            if (localActiveTickers.size >= MIN_PREVIOUS_ACTIVE_FOR_DROP_GUARD && cleanRemoteList.size <= 1) {
                Log.w(
                    TAG,
                    "Refusing collapsed remote Master Quality pool (${cleanRemoteList.size} active vs local ${localActiveTickers.size})"
                )
                return@withLock null
            }

            val isNewer = remoteUpdatedAtMillis > localUpdatedAt
            val localEmpty = localActiveTickers.isEmpty()
            if (!isNewer && !localEmpty && !(forceApplyIfDifferent && remoteTickerSet != localActiveTickers && remoteUpdatedAtMillis >= localUpdatedAt)) {
                return@withLock null
            }

            val stockBySymbol = HashMap<String, IntradayStock>(universeStocks.size * 2)
            val stockByTicker = HashMap<String, IntradayStock>(universeStocks.size * 2)
            for (s in universeStocks) {
                val symNorm = normalizeSymbol(s.metadata.symbol)
                stockBySymbol[symNorm] = s
                val tickerNorm = symNorm.substringBefore('.')
                if (tickerNorm !in stockByTicker || symNorm.endsWith(".NS")) {
                    stockByTicker[tickerNorm] = s
                }
            }

            val existingByTicker = HashMap<String, QualityFundamentalStock>(existingRows.size * 2)
            for (row in existingRows) {
                val t = normalizeSymbol(row.symbol).substringBefore('.')
                if (t !in existingByTicker || row.symbol.endsWith(".NS", ignoreCase = true)) {
                    existingByTicker[t] = row
                }
            }

            val effectiveDate = scanDate.ifBlank { formatIstDate(remoteUpdatedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()) }
            val effectiveTs = remoteUpdatedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            val merged = LinkedHashMap<String, QualityFundamentalStock>()

            for (raw in cleanRemoteList) {
                val ticker = raw.substringBefore('.')
                val existing = existingByTicker[ticker]
                val matchedStock = stockBySymbol[raw] ?: stockByTicker[ticker]
                val entry = when {
                    existing != null -> existing.copy(
                        status = QualityStockStatus.ACTIVE,
                        lastRefreshedDate = effectiveDate,
                        evaluatedAtMillis = effectiveTs
                    )
                    matchedStock != null -> matchedStock.toQualityFundamentalStock(
                        status = QualityStockStatus.ACTIVE,
                        evaluatedAtMillis = effectiveTs,
                        lastRefreshedDate = effectiveDate
                    )
                    else -> {
                        val symbolKey = if (raw.contains('.')) raw else "$ticker.NS"
                        createRemoteStubEntry(
                            symbol = symbolKey,
                            ticker = ticker,
                            scanDate = effectiveDate,
                            evaluatedAtMillis = effectiveTs
                        )
                    }
                }
                merged[normalizeSymbol(entry.symbol)] = entry
            }

            for (existing in existingRows) {
                val ticker = normalizeSymbol(existing.symbol).substringBefore('.')
                if (ticker !in remoteTickerSet) {
                    val norm = normalizeSymbol(existing.symbol)
                    if (norm !in merged) {
                        merged[norm] = existing.copy(
                            status = QualityStockStatus.REMOVED,
                            lastRefreshedDate = effectiveDate,
                            evaluatedAtMillis = effectiveTs
                        )
                    }
                }
            }

            if (merged.isNotEmpty()) {
                dao.upsertAll(merged.values.toList())
            }
            runCatching { prefsRepository.setLastMasterScanMeta(effectiveDate, effectiveTs) }
            runCatching {
                DataFreshnessPolicy.markFetched(MASTER_QUALITY_FRESHNESS_KEY, DataTier.TIER_3_DAILY, effectiveTs)
                DataFreshnessPolicy.markFetched(MASTER_QUALITY_FRESHNESS_KEY, DataTier.TIER_4_QUARTERLY, effectiveTs)
            }

            MasterQualitySummary(
                activeCount = merged.values.count { it.status == QualityStockStatus.ACTIVE },
                removedCount = merged.values.count { it.status == QualityStockStatus.REMOVED },
                lastRefreshedDate = effectiveDate,
                lastEvaluatedAtMillis = effectiveTs
            )
        }
    }

    suspend fun runDailyScanIfNeededWithResult(
        screener: SavedScreener,
        stocks: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis(),
        forceRefresh: Boolean = false
    ): MasterQualityScanResult = withContext(Dispatchers.IO) {
        if (stocks.isEmpty()) {
            val existingRows = runCatching { dao.getAll() }.getOrDefault(emptyList())
            val prevActive = existingRows.count { it.status == QualityStockStatus.ACTIVE }
            return@withContext MasterQualityScanResult.Aborted(
                evaluatedUniverseCount = 0,
                totalExpectedCount = existingRows.size,
                previousActiveCount = prevActive,
                newActiveCount = 0,
                userMessage = buildAbortMessage(0, existingRows.size, prevActive, 0)
            )
        }
        val todayIst = formatIstDate(nowMillis)
        val lastScanDate = runCatching { prefsRepository.getLastMasterScanDate() }.getOrDefault("")
        val existingCount = runCatching { dao.countActive() + dao.countRemoved() }.getOrDefault(0)
        val tier3Due = DataFreshnessPolicy.shouldFetch(
            symbol = MASTER_QUALITY_FRESHNESS_KEY,
            tier = DataTier.TIER_3_DAILY,
            nowMillis = nowMillis,
            forceRefresh = forceRefresh
        )
        val shouldRun = forceRefresh ||
            lastScanDate != todayIst ||
            existingCount == 0 ||
            tier3Due

        if (!shouldRun) return@withContext MasterQualityScanResult.SkippedUpToDate
        evaluateAndPersistWithResult(
            screener = screener,
            stocks = stocks,
            scanDateIst = todayIst,
            nowMillis = nowMillis,
            markFreshness = true
        )
    }

    suspend fun runDailyScanIfNeeded(
        screener: SavedScreener,
        stocks: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis(),
        forceRefresh: Boolean = false
    ): MasterQualitySummary? = when (
        val res = runDailyScanIfNeededWithResult(screener, stocks, nowMillis, forceRefresh)
    ) {
        is MasterQualityScanResult.Saved -> res.summary
        else -> null
    }

    suspend fun runAndSaveQualityListWithResult(
        screener: SavedScreener,
        stocks: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis()
    ): MasterQualityScanResult = runDailyScanIfNeededWithResult(
        screener = screener,
        stocks = stocks,
        nowMillis = nowMillis,
        forceRefresh = true
    )

    suspend fun runAndSaveQualityList(
        screener: SavedScreener,
        stocks: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis()
    ): MasterQualitySummary? = runDailyScanIfNeeded(
        screener = screener,
        stocks = stocks,
        nowMillis = nowMillis,
        forceRefresh = true
    )

    suspend fun reevaluateFromCacheWithResult(
        screener: SavedScreener,
        stocks: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis()
    ): MasterQualityScanResult = withContext(Dispatchers.IO) {
        if (stocks.isEmpty()) {
            val existingRows = runCatching { dao.getAll() }.getOrDefault(emptyList())
            val prevActive = existingRows.count { it.status == QualityStockStatus.ACTIVE }
            return@withContext MasterQualityScanResult.Aborted(
                evaluatedUniverseCount = 0,
                totalExpectedCount = existingRows.size,
                previousActiveCount = prevActive,
                newActiveCount = 0,
                userMessage = buildAbortMessage(0, existingRows.size, prevActive, 0)
            )
        }
        val todayIst = formatIstDate(nowMillis)
        evaluateAndPersistWithResult(
            screener = screener,
            stocks = stocks,
            scanDateIst = todayIst,
            nowMillis = nowMillis,
            markFreshness = false
        )
    }

    suspend fun reevaluateFromCache(
        screener: SavedScreener,
        stocks: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis()
    ): MasterQualitySummary? = when (
        val res = reevaluateFromCacheWithResult(screener, stocks, nowMillis)
    ) {
        is MasterQualityScanResult.Saved -> res.summary
        else -> null
    }

    /**
     * One-time local Room recalculation pass updating every cached [QualityFundamentalStock.fsScore]
     * strictly from [FundamentalScoreEngine] without altering daily freshness metadata or making network calls.
     */
    suspend fun recalculateAllCachedScores(stocks: List<IntradayStock>): Int = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            val existingRows = runCatching { dao.getAll() }.getOrDefault(emptyList())
            if (existingRows.isEmpty()) return@withLock 0
            val liveBySymbol = HashMap<String, IntradayStock>(stocks.size * 2)
            for (stock in stocks) {
                liveBySymbol[normalizeSymbol(stock.metadata.symbol)] = stock
            }
            val updated = ArrayList<QualityFundamentalStock>(existingRows.size)
            val ssUpdates = HashMap<String, com.example.domain.model.ShareholdingScoreSummary>(existingRows.size)
            for (row in existingRows) {
                val live = liveBySymbol[normalizeSymbol(row.symbol)]
                val baseFunds = live?.metadata?.fundamentals
                val mergedFunds = if (baseFunds != null) {
                    baseFunds.copy(
                        peRatio = row.pe.takeIf { it.isFinite() && it > 0.0 } ?: baseFunds.peRatio,
                        roePct = row.roe.takeIf { it.isFinite() } ?: baseFunds.roePct,
                        roicPct = row.roce ?: baseFunds.roicPct,
                        qoqGrowthPct = row.qoqGrowthPct,
                        qoqYoyGrowthPct = row.qoqYoyGrowthPct,
                        ttmGrowthPct = row.ttmGrowthPct,
                        yoyGrowthPct = row.yoyGrowthPct,
                        salesYoyGrowthPct = row.salesGrowth ?: baseFunds.salesYoyGrowthPct,
                        profitQoqGrowthPct = row.patQoqPct ?: baseFunds.profitQoqGrowthPct,
                        profitQoqYoyGrowthPct = row.patQoyPct ?: baseFunds.profitQoqYoyGrowthPct,
                        profitTtmGrowthPct = row.patTtmPct ?: baseFunds.profitTtmGrowthPct,
                        profitYoyGrowthPct = row.patYoyPct ?: row.profitGrowth ?: baseFunds.profitYoyGrowthPct,
                        ebitdaQoqGrowthPct = row.opProfitQoqPct ?: baseFunds.ebitdaQoqGrowthPct,
                        ebitdaQoqYoyGrowthPct = row.opProfitQoyPct ?: baseFunds.ebitdaQoqYoyGrowthPct,
                        ebitdaTtmGrowthPct = row.opProfitTtmPct ?: baseFunds.ebitdaTtmGrowthPct,
                        ebitdaYoyGrowthPct = row.opProfitYoyPct ?: baseFunds.ebitdaYoyGrowthPct,
                        operatingMarginPct = row.opm ?: baseFunds.operatingMarginPct,
                        netMarginPct = row.npm ?: baseFunds.netMarginPct,
                        ebitdaMarginPct = row.ebitda ?: baseFunds.ebitdaMarginPct
                    )
                } else {
                    com.example.domain.model.FundamentalMetrics(
                        qoqGrowthPct = row.qoqGrowthPct,
                        qoqYoyGrowthPct = row.qoqYoyGrowthPct,
                        ttmGrowthPct = row.ttmGrowthPct,
                        yoyGrowthPct = row.yoyGrowthPct,
                        peRatio = row.pe,
                        roePct = row.roe,
                        salesYoyGrowthPct = row.salesGrowth,
                        profitQoqGrowthPct = row.patQoqPct,
                        profitQoqYoyGrowthPct = row.patQoyPct,
                        profitTtmGrowthPct = row.patTtmPct,
                        profitYoyGrowthPct = row.patYoyPct ?: row.profitGrowth,
                        ebitdaQoqGrowthPct = row.opProfitQoqPct,
                        ebitdaQoqYoyGrowthPct = row.opProfitQoyPct,
                        ebitdaTtmGrowthPct = row.opProfitTtmPct,
                        ebitdaYoyGrowthPct = row.opProfitYoyPct,
                        roicPct = row.roce,
                        operatingMarginPct = row.opm,
                        netMarginPct = row.npm,
                        ebitdaMarginPct = row.ebitda
                    )
                }
                val newFs = com.example.domain.indicator.FundamentalScoreEngine.calculate(mergedFunds).score
                val newRs = com.example.domain.indicator.ReturnScoreCalculator.evaluate(
                    return1D = null,
                    return1W = row.return1W,
                    return1M = row.return1M,
                    return3M = row.return3M,
                    return6M = row.return6M,
                    return1Y = row.return1Y,
                    return5Y = row.return5Y,
                    return3Y = row.return3Y
                ).returnScore
                val livePdf = live?.shareholdingPdf
                val pQoq = row.promoterQoqPct ?: livePdf?.promoterQoqPct
                val fQoq = row.fiiQoqPct ?: livePdf?.fiiQoqPct
                val dQoq = row.diiQoqPct ?: livePdf?.diiQoqPct
                val pdfQoq = row.pdfQoqPct ?: livePdf?.takeIf {
                    it.latestPdfPct > 0.0 || it.previousPdfPct > 0.0 || kotlin.math.abs(it.qoqChangePct) > 1e-9
                }?.qoqChangePct
                val newSs = com.example.domain.indicator.UnifiedScoreEngine.computeShareholdingScore(
                    promoterQoq = pQoq,
                    fiiQoq = fQoq,
                    diiQoq = dQoq,
                    pdfQoq = pdfQoq
                )
                if (newSs != null) {
                    val combinedFPct = when {
                        pQoq != null && fQoq != null && dQoq != null -> pQoq + fQoq + dQoq
                        else -> pdfQoq
                    }
                    ssUpdates[row.symbol] = com.example.domain.model.ShareholdingScoreSummary(
                        score = newSs,
                        rating = com.example.domain.indicator.UnifiedScoreEngine.ratingForShareholdingScore(newSs),
                        promoterLatestPct = row.promoterHolding ?: livePdf?.promoterLatestPct,
                        promoterQoqPct = pQoq,
                        fiiLatestPct = row.fiiHolding ?: livePdf?.fiiLatestPct,
                        fiiQoqPct = fQoq,
                        diiLatestPct = row.diiHolding ?: livePdf?.diiLatestPct,
                        diiQoqPct = dQoq,
                        pdfLatestPct = row.pdfLatestPct ?: livePdf?.latestPdfPct,
                        pdfQoqPct = combinedFPct,
                        latestQuarterLabel = livePdf?.latestQuarterLabel,
                        previousQuarterLabel = livePdf?.previousQuarterLabel,
                        hasData = true
                    )
                }
                val nextOpQoq = row.opProfitQoqPct ?: mergedFunds.ebitdaQoqGrowthPct
                val nextOpQoy = row.opProfitQoyPct ?: mergedFunds.ebitdaQoqYoyGrowthPct
                val nextOpTtm = row.opProfitTtmPct ?: mergedFunds.ebitdaTtmGrowthPct
                val nextOpYoy = row.opProfitYoyPct ?: mergedFunds.ebitdaYoyGrowthPct
                val nextPatQoq = row.patQoqPct ?: mergedFunds.profitQoqGrowthPct
                val nextPatQoy = row.patQoyPct ?: mergedFunds.profitQoqYoyGrowthPct
                val nextPatTtm = row.patTtmPct ?: mergedFunds.profitTtmGrowthPct
                val nextPatYoy = row.patYoyPct ?: mergedFunds.profitYoyGrowthPct
                if (newFs != row.fsScore ||
                    newRs != row.rsScore ||
                    newSs != row.ssScore ||
                    pQoq != row.promoterQoqPct ||
                    fQoq != row.fiiQoqPct ||
                    dQoq != row.diiQoqPct ||
                    pdfQoq != row.pdfQoqPct ||
                    nextOpQoq != row.opProfitQoqPct ||
                    nextOpQoy != row.opProfitQoyPct ||
                    nextOpTtm != row.opProfitTtmPct ||
                    nextOpYoy != row.opProfitYoyPct ||
                    nextPatQoq != row.patQoqPct ||
                    nextPatQoy != row.patQoyPct ||
                    nextPatTtm != row.patTtmPct ||
                    nextPatYoy != row.patYoyPct
                ) {
                    updated.add(
                        row.copy(
                            fsScore = newFs,
                            rsScore = newRs,
                            ssScore = newSs,
                            promoterQoqPct = pQoq,
                            fiiQoqPct = fQoq,
                            diiQoqPct = dQoq,
                            pdfQoqPct = pdfQoq,
                            opProfitQoqPct = nextOpQoq,
                            opProfitQoyPct = nextOpQoy,
                            opProfitTtmPct = nextOpTtm,
                            opProfitYoyPct = nextOpYoy,
                            patQoqPct = nextPatQoq,
                            patQoyPct = nextPatQoy,
                            patTtmPct = nextPatTtm,
                            patYoyPct = nextPatYoy
                        )
                    )
                }
            }
            if (updated.isNotEmpty()) {
                dao.upsertAll(updated)
            }
            if (ssUpdates.isNotEmpty()) {
                com.example.domain.indicator.UnifiedScoreEngine.publishShareholdingUpdates(ssUpdates)
            }
            updated.size
        }
    }

    suspend fun evaluateAndPersistWithResult(
        screener: SavedScreener,
        stocks: List<IntradayStock>,
        scanDateIst: String,
        nowMillis: Long = System.currentTimeMillis(),
        markFreshness: Boolean = true
    ): MasterQualityScanResult = scanMutex.withLock {
        val existingRows = runCatching { dao.getAll() }.getOrDefault(emptyList())
        val previousActiveCount = existingRows.count { it.status == QualityStockStatus.ACTIVE }
        val dedupedUniverse = withContext(Dispatchers.Default) {
            deduplicateAndSortUniverse(stocks)
        }
        val evaluatedCount = dedupedUniverse.size
        val totalExpectedCount = maxOf(evaluatedCount, existingRows.size)

        // Early safety guard: refuse to overwrite Room/Firestore from a partial or subset universe
        if (evaluatedCount < MIN_SAFE_UNIVERSE_COUNT) {
            val msg = buildAbortMessage(
                evaluatedUniverseCount = evaluatedCount,
                totalExpectedCount = totalExpectedCount,
                previousActiveCount = previousActiveCount,
                newActiveCount = 0
            )
            Log.w(TAG, msg)
            return@withLock MasterQualityScanResult.Aborted(
                evaluatedUniverseCount = evaluatedCount,
                totalExpectedCount = totalExpectedCount,
                previousActiveCount = previousActiveCount,
                newActiveCount = 0,
                userMessage = msg
            )
        }

        // Hydrate full universe with cached Room QualityFundamentalStock records (never clobbering real live values)
        val cachedBySymbol = HashMap<String, QualityFundamentalStock>(existingRows.size * 2)
        val cachedByTicker = HashMap<String, QualityFundamentalStock>(existingRows.size * 2)
        for (row in existingRows) {
            val norm = normalizeSymbol(row.symbol)
            cachedBySymbol[norm] = row
            val ticker = norm.substringBefore('.')
            if (ticker !in cachedByTicker || norm.endsWith(".NS")) {
                cachedByTicker[ticker] = row
            }
        }
        val hydratedUniverse = withContext(Dispatchers.Default) {
            dedupedUniverse.map { live ->
                val norm = normalizeSymbol(live.metadata.symbol)
                val cached = cachedBySymbol[norm] ?: cachedByTicker[norm.substringBefore('.')]
                hydrateStockForMasterScan(live, cached)
            }
        }

        // Compute UnifiedScoreEngine scores across the FULL hydrated universe BEFORE evaluating conditions
        com.example.domain.indicator.UnifiedScoreEngine.computeBatch(hydratedUniverse)

        // Single immutable deterministic pass on Dispatchers.Default forced to FULL_UNIVERSE
        val fullUniverseScreener = screener.copy(
            basePoolMode = ScreenerBasePool.FULL_UNIVERSE,
            marketCapMin = MarketCapMinFilter.ALL
        )
        val criteria = fullUniverseScreener.toCriteria(query = "")

        val passingStocks = withContext(Dispatchers.Default) {
            runCatching {
                ScreenerEvaluator.filterAndSort(hydratedUniverse, criteria, alreadyDeduplicated = true)
            }.getOrElse { err ->
                Log.w(TAG, "Master Quality evaluation failed: ${err.message}")
                emptyList()
            }
        }

        val newActiveCount = passingStocks.size
        if (shouldAbortOverwrite(evaluatedCount, newActiveCount, previousActiveCount)) {
            val msg = buildAbortMessage(
                evaluatedUniverseCount = evaluatedCount,
                totalExpectedCount = totalExpectedCount,
                previousActiveCount = previousActiveCount,
                newActiveCount = newActiveCount
            )
            Log.w(TAG, msg)
            return@withLock MasterQualityScanResult.Aborted(
                evaluatedUniverseCount = evaluatedCount,
                totalExpectedCount = totalExpectedCount,
                previousActiveCount = previousActiveCount,
                newActiveCount = newActiveCount,
                userMessage = msg
            )
        }

        val merged = withContext(Dispatchers.Default) {
            val stockBySymbol = HashMap<String, IntradayStock>(hydratedUniverse.size * 2)
            for (stock in hydratedUniverse) {
                stockBySymbol[normalizeSymbol(stock.metadata.symbol)] = stock
            }
            val passingSymbols = passingStocks.mapTo(HashSet(passingStocks.size * 2)) {
                normalizeSymbol(it.metadata.symbol)
            }
            computeMergedEntries(
                existingEntries = existingRows,
                passingStocks = passingStocks,
                stockBySymbol = stockBySymbol,
                passingSymbols = passingSymbols,
                scanDateIst = scanDateIst,
                nowMillis = nowMillis
            )
        }

        // Atomic single-transaction replace in Room
        dao.replaceAllAtomic(merged)

        if (markFreshness) {
            runCatching { prefsRepository.setLastMasterScanMeta(scanDateIst, nowMillis) }
            runCatching {
                DataFreshnessPolicy.markFetched(MASTER_QUALITY_FRESHNESS_KEY, DataTier.TIER_3_DAILY, nowMillis)
                DataFreshnessPolicy.markFetched(MASTER_QUALITY_FRESHNESS_KEY, DataTier.TIER_4_QUARTERLY, nowMillis)
            }
        } else {
            runCatching { prefsRepository.setLastMasterScanMeta(scanDateIst, nowMillis) }
        }

        MasterQualityScanResult.Saved(
            MasterQualitySummary(
                activeCount = merged.count { it.status == QualityStockStatus.ACTIVE },
                removedCount = merged.count { it.status == QualityStockStatus.REMOVED },
                lastRefreshedDate = scanDateIst,
                lastEvaluatedAtMillis = nowMillis
            )
        )
    }

    suspend fun evaluateAndPersist(
        screener: SavedScreener,
        stocks: List<IntradayStock>,
        scanDateIst: String,
        nowMillis: Long = System.currentTimeMillis(),
        markFreshness: Boolean = true
    ): MasterQualitySummary? = when (
        val res = evaluateAndPersistWithResult(screener, stocks, scanDateIst, nowMillis, markFreshness)
    ) {
        is MasterQualityScanResult.Saved -> res.summary
        else -> null
    }

    companion object {
        private const val TAG = "MasterQualityRepo"
        const val MASTER_QUALITY_FRESHNESS_KEY = "__MASTER_QUALITY_UNIVERSE__"
        const val MIN_SAFE_UNIVERSE_COUNT = 1000
        const val MIN_PREVIOUS_ACTIVE_FOR_DROP_GUARD = 50
        const val MIN_RETENTION_RATIO = 0.2

        fun shouldAbortOverwrite(
            evaluatedUniverseCount: Int,
            newActiveCount: Int,
            previousActiveCount: Int
        ): Boolean =
            evaluatedUniverseCount < MIN_SAFE_UNIVERSE_COUNT ||
                newActiveCount == 0 ||
                (previousActiveCount >= MIN_PREVIOUS_ACTIVE_FOR_DROP_GUARD &&
                    newActiveCount < previousActiveCount * MIN_RETENTION_RATIO)

        fun buildAbortMessage(
            evaluatedUniverseCount: Int,
            totalExpectedCount: Int,
            previousActiveCount: Int,
            newActiveCount: Int
        ): String {
            val denom = maxOf(totalExpectedCount, evaluatedUniverseCount)
            return if (evaluatedUniverseCount < MIN_SAFE_UNIVERSE_COUNT) {
                "Scan aborted: only $evaluatedUniverseCount/$denom stocks evaluated. Previous Master Quality list kept safe."
            } else {
                "Scan aborted: only $newActiveCount/$previousActiveCount active stocks matched ($evaluatedUniverseCount evaluated). Previous Master Quality list kept safe."
            }
        }

        /**
         * Deterministically deduplicates stocks (preferring `.NS` over `.BO` for duplicate tickers)
         * and sorts by normalized symbol so repeated scans yield identical results.
         */
        fun deduplicateAndSortUniverse(stocks: List<IntradayStock>): List<IntradayStock> {
            if (stocks.isEmpty()) return emptyList()
            val byTicker = HashMap<String, IntradayStock>(stocks.size * 2)
            for (stock in stocks) {
                val symNorm = normalizeSymbol(stock.metadata.symbol)
                if (symNorm.isEmpty()) continue
                val ticker = symNorm.substringBefore('.')
                val existing = byTicker[ticker]
                if (existing == null) {
                    byTicker[ticker] = stock
                } else {
                    val existingSym = normalizeSymbol(existing.metadata.symbol)
                    val preferNew = (!existingSym.endsWith(".NS") && symNorm.endsWith(".NS")) ||
                        (existingSym.endsWith(".NS") == symNorm.endsWith(".NS") && symNorm < existingSym)
                    if (preferNew) {
                        byTicker[ticker] = stock
                    }
                }
            }
            return byTicker.values.sortedBy { normalizeSymbol(it.metadata.symbol) }
        }

        /**
         * Safely hydrates a live universe stock with non-stub cached Room [QualityFundamentalStock]
         * fields without ever overwriting non-zero live data with zeros from remote stub rows.
         */
        fun hydrateStockForMasterScan(
            live: IntradayStock,
            cached: QualityFundamentalStock?
        ): IntradayStock {
            if (cached == null) return live
            val isStub = cached.marketCapCr <= 0L &&
                cached.pe <= 0.0 &&
                cached.roe == 0.0 &&
                cached.salesGrowth == null &&
                cached.profitGrowth == null &&
                cached.opm == null &&
                cached.npm == null &&
                cached.ebitda == null &&
                cached.return1W == null &&
                cached.return1M == null &&
                cached.return1Y == null &&
                cached.promoterQoqPct == null &&
                cached.fiiQoqPct == null &&
                cached.diiQoqPct == null &&
                cached.pdfQoqPct == null
            if (isStub) return live

            val curFunds = live.metadata.fundamentals
            val nextMcap = if (live.metadata.marketCapCr > 0L) live.metadata.marketCapCr else cached.marketCapCr
            val nextPe = if (curFunds.peRatio.isFinite() && curFunds.peRatio > 0.0) curFunds.peRatio else cached.pe
            val nextRoe = if (curFunds.roePct.isFinite() && curFunds.roePct != 0.0) curFunds.roePct else cached.roe
            val nextFunds = curFunds.copy(
                peRatio = nextPe,
                roePct = nextRoe,
                roicPct = curFunds.roicPct ?: cached.roce,
                qoqGrowthPct = if (curFunds.qoqGrowthPct != 0.0) curFunds.qoqGrowthPct else cached.qoqGrowthPct,
                qoqYoyGrowthPct = if (curFunds.qoqYoyGrowthPct != 0.0) curFunds.qoqYoyGrowthPct else cached.qoqYoyGrowthPct,
                ttmGrowthPct = if (curFunds.ttmGrowthPct != 0.0) curFunds.ttmGrowthPct else cached.ttmGrowthPct,
                yoyGrowthPct = if (curFunds.yoyGrowthPct != 0.0) curFunds.yoyGrowthPct else cached.yoyGrowthPct,
                salesYoyGrowthPct = curFunds.salesYoyGrowthPct ?: cached.salesGrowth,
                profitQoqGrowthPct = curFunds.profitQoqGrowthPct ?: cached.patQoqPct,
                profitQoqYoyGrowthPct = curFunds.profitQoqYoyGrowthPct ?: cached.patQoyPct,
                profitTtmGrowthPct = curFunds.profitTtmGrowthPct ?: cached.patTtmPct,
                profitYoyGrowthPct = curFunds.profitYoyGrowthPct ?: cached.patYoyPct ?: cached.profitGrowth,
                ebitdaQoqGrowthPct = curFunds.ebitdaQoqGrowthPct ?: cached.opProfitQoqPct,
                ebitdaQoqYoyGrowthPct = curFunds.ebitdaQoqYoyGrowthPct ?: cached.opProfitQoyPct,
                ebitdaTtmGrowthPct = curFunds.ebitdaTtmGrowthPct ?: cached.opProfitTtmPct,
                ebitdaYoyGrowthPct = curFunds.ebitdaYoyGrowthPct ?: cached.opProfitYoyPct,
                operatingMarginPct = curFunds.operatingMarginPct ?: cached.opm,
                netMarginPct = curFunds.netMarginPct ?: cached.npm,
                ebitdaMarginPct = curFunds.ebitdaMarginPct ?: cached.ebitda
            )
            val nextMetadata = live.metadata.copy(
                companyName = live.metadata.companyName.ifBlank { cached.companyName },
                sector = live.metadata.sector.ifBlank { cached.sector },
                marketCapCr = nextMcap,
                fundamentals = nextFunds
            )
            val nextMargin = if (live.marginSummary.hasData) {
                live.marginSummary
            } else {
                live.marginSummary.copy(
                    score = cached.msScore,
                    rating = com.example.domain.indicator.MarginScoreCalculator.ratingForScore(cached.msScore),
                    opmPct = cached.opm ?: live.marginSummary.opmPct,
                    npmPct = cached.npm ?: live.marginSummary.npmPct,
                    ebitdaMarginPct = cached.ebitda ?: live.marginSummary.ebitdaMarginPct,
                    marginDeltaPct = cached.marginDeltaPct ?: live.marginSummary.marginDeltaPct,
                    hasData = true
                )
            }
            val nextReturn = if (live.returnSummary.hasAnyMultiPeriodData) {
                live.returnSummary.copy(
                    return1W = live.returnSummary.return1W ?: cached.return1W,
                    return1M = live.returnSummary.return1M ?: cached.return1M,
                    return3M = live.returnSummary.return3M ?: cached.return3M,
                    return6M = live.returnSummary.return6M ?: cached.return6M,
                    return1Y = live.returnSummary.return1Y ?: cached.return1Y,
                    return3Y = live.returnSummary.return3Y ?: cached.return3Y,
                    return5Y = live.returnSummary.return5Y ?: cached.return5Y
                )
            } else {
                val hasCachedReturns = listOf(
                    cached.return1W, cached.return1M, cached.return3M,
                    cached.return6M, cached.return1Y, cached.return3Y, cached.return5Y
                ).any { it != null }
                if (hasCachedReturns) {
                    live.returnSummary.copy(
                        return1D = live.changePercent,
                        return1W = cached.return1W,
                        return1M = cached.return1M,
                        return3M = cached.return3M,
                        return6M = cached.return6M,
                        return1Y = cached.return1Y,
                        return3Y = cached.return3Y,
                        return5Y = cached.return5Y,
                        returnScore = cached.rsScore,
                        rating = com.example.domain.indicator.ReturnScoreCalculator.ratingForScore(cached.rsScore),
                        hasAnyMultiPeriodData = true
                    )
                } else {
                    live.returnSummary
                }
            }
            val hasCachedPdf = cached.pdfQoqPct != null ||
                cached.promoterQoqPct != null ||
                cached.fiiQoqPct != null ||
                cached.diiQoqPct != null ||
                cached.pdfLatestPct != null ||
                cached.promoterHolding != null ||
                cached.fiiHolding != null ||
                cached.diiHolding != null
            val nextPdf = live.shareholdingPdf ?: if (hasCachedPdf) {
                val hasAllSplitQoq = cached.promoterQoqPct != null &&
                    cached.fiiQoqPct != null &&
                    cached.diiQoqPct != null
                val resolvedPdfQoq = when {
                    cached.pdfQoqPct != null -> cached.pdfQoqPct
                    hasAllSplitQoq -> (cached.promoterQoqPct ?: 0.0) + (cached.fiiQoqPct ?: 0.0) + (cached.diiQoqPct ?: 0.0)
                    else -> 0.0
                }
                ShareholdingPdfMetric(
                    latestPdfPct = cached.pdfLatestPct ?: 0.0,
                    previousPdfPct = (cached.pdfLatestPct ?: 0.0) - resolvedPdfQoq,
                    qoqChangePct = resolvedPdfQoq,
                    promoterLatestPct = cached.promoterHolding,
                    fiiLatestPct = cached.fiiHolding,
                    diiLatestPct = cached.diiHolding,
                    promoterQoqPct = cached.promoterQoqPct,
                    fiiQoqPct = cached.fiiQoqPct,
                    diiQoqPct = cached.diiQoqPct,
                    fetchedAtMillis = cached.evaluatedAtMillis
                )
            } else {
                null
            }
            return live.copy(
                metadata = nextMetadata,
                marginSummary = nextMargin,
                returnSummary = nextReturn,
                shareholdingPdf = nextPdf
            )
        }

        fun formatIstDate(epochMillis: Long = System.currentTimeMillis()): String =
            MarketHoursUtil.istDateFormat("yyyy-MM-dd").format(Date(epochMillis))

        fun normalizeSymbol(symbol: String): String =
            symbol.trim().uppercase(Locale.US)

        /**
         * Pure transition helper:
         * - Passing stocks are stored/updated with [QualityStockStatus.ACTIVE].
         * - Previously saved stocks that fail after a daily scan are retained with
         *   [QualityStockStatus.REMOVED] so custom screeners exclude them cleanly.
         */
        fun computeMergedEntries(
            existingEntries: List<QualityFundamentalStock>,
            passingStocks: List<IntradayStock>,
            stockBySymbol: Map<String, IntradayStock>,
            passingSymbols: Set<String>,
            scanDateIst: String,
            nowMillis: Long
        ): List<QualityFundamentalStock> {
            val result = LinkedHashMap<String, QualityFundamentalStock>()

            val existingBySymbol = existingEntries.associateBy { normalizeSymbol(it.symbol) }

            for (stock in passingStocks) {
                val norm = normalizeSymbol(stock.metadata.symbol)
                result[norm] = stock.toQualityFundamentalStock(
                    status = QualityStockStatus.ACTIVE,
                    evaluatedAtMillis = nowMillis,
                    lastRefreshedDate = scanDateIst,
                    previous = existingBySymbol[norm]
                )
            }

            for (existing in existingEntries) {
                val norm = normalizeSymbol(existing.symbol)
                if (norm !in passingSymbols) {
                    val refreshed = stockBySymbol[norm]
                    result[norm] = refreshed?.toQualityFundamentalStock(
                        status = QualityStockStatus.REMOVED,
                        evaluatedAtMillis = nowMillis,
                        lastRefreshedDate = scanDateIst,
                        previous = existing
                    ) ?: existing.copy(
                        status = QualityStockStatus.REMOVED,
                        evaluatedAtMillis = nowMillis,
                        lastRefreshedDate = scanDateIst
                    )
                }
            }

            return result.values.toList()
        }

        /**
         * Filters [liveStocks] to active rows in [cachedBySymbol] and overlays their cached static,
         * fundamental, margin, shareholding, and return fields onto the live Tier 1 price/volume quote.
         * Valuation ratios (`peRatio`, `marketCapCr`) are recomputed locally from `lastPrice`.
         */
        fun filterAndOverlayCachedFundamentals(
            liveStocks: List<IntradayStock>,
            cachedBySymbol: Map<String, QualityFundamentalStock>
        ): List<IntradayStock> {
            if (cachedBySymbol.isEmpty()) return emptyList()
            val out = ArrayList<IntradayStock>(cachedBySymbol.size.coerceAtMost(liveStocks.size))
            for (stock in liveStocks) {
                val cached = cachedBySymbol[normalizeSymbol(stock.metadata.symbol)] ?: continue
                if (cached.status != QualityStockStatus.ACTIVE) continue
                out.add(overlayCachedFundamentals(stock, cached))
            }
            return out
        }

        fun overlayCachedFundamentals(
            live: IntradayStock,
            cached: QualityFundamentalStock
        ): IntradayStock {
            val localPe = CandleMergeUtil.computeLocalPe(
                price = live.lastPrice,
                eps = cached.eps,
                fallbackPe = cached.pe
            )
            val localMcapCr = CandleMergeUtil.computeLocalMarketCapCr(
                price = live.lastPrice,
                sharesOutstanding = cached.sharesOutstanding,
                fallbackMarketCapCr = cached.marketCapCr
            )
            val curFunds = live.metadata.fundamentals
            val nextFunds = curFunds.copy(
                peRatio = localPe,
                roePct = cached.roe,
                roicPct = cached.roce ?: curFunds.roicPct,
                qoqGrowthPct = cached.qoqGrowthPct,
                qoqYoyGrowthPct = cached.qoqYoyGrowthPct,
                ttmGrowthPct = cached.ttmGrowthPct,
                yoyGrowthPct = cached.yoyGrowthPct,
                salesYoyGrowthPct = cached.salesGrowth ?: curFunds.salesYoyGrowthPct,
                profitQoqGrowthPct = cached.patQoqPct ?: curFunds.profitQoqGrowthPct,
                profitQoqYoyGrowthPct = cached.patQoyPct ?: curFunds.profitQoqYoyGrowthPct,
                profitTtmGrowthPct = cached.patTtmPct ?: curFunds.profitTtmGrowthPct,
                profitYoyGrowthPct = cached.patYoyPct ?: cached.profitGrowth ?: curFunds.profitYoyGrowthPct,
                ebitdaQoqGrowthPct = cached.opProfitQoqPct ?: curFunds.ebitdaQoqGrowthPct,
                ebitdaQoqYoyGrowthPct = cached.opProfitQoyPct ?: curFunds.ebitdaQoqYoyGrowthPct,
                ebitdaTtmGrowthPct = cached.opProfitTtmPct ?: curFunds.ebitdaTtmGrowthPct,
                ebitdaYoyGrowthPct = cached.opProfitYoyPct ?: curFunds.ebitdaYoyGrowthPct,
                operatingMarginPct = cached.opm ?: curFunds.operatingMarginPct,
                netMarginPct = cached.npm ?: curFunds.netMarginPct,
                ebitdaMarginPct = cached.ebitda ?: curFunds.ebitdaMarginPct
            )
            val nextMetadata = live.metadata.copy(
                companyName = cached.companyName.ifBlank { live.metadata.companyName },
                sector = cached.sector.ifBlank { live.metadata.sector },
                marketCapCr = localMcapCr,
                fundamentals = nextFunds
            )
            val hasAnyFundamentalSignal = listOf(
                nextFunds.salesQoqGrowthPct, nextFunds.salesQoqYoyGrowthPct,
                nextFunds.salesTtmGrowthPct, nextFunds.salesYoyGrowthPct,
                nextFunds.profitQoqGrowthPct, nextFunds.profitQoqYoyGrowthPct,
                nextFunds.profitTtmGrowthPct, nextFunds.profitYoyGrowthPct,
                nextFunds.epsQoqGrowthPct, nextFunds.epsQoqYoyGrowthPct,
                nextFunds.epsTtmGrowthPct, nextFunds.epsYoyGrowthPct,
                nextFunds.ebitdaQoqGrowthPct, nextFunds.ebitdaQoqYoyGrowthPct,
                nextFunds.ebitdaTtmGrowthPct, nextFunds.ebitdaYoyGrowthPct
            ).any { it != null && it.isFinite() } ||
                nextFunds.qoqGrowthPct != 0.0 ||
                nextFunds.qoqYoyGrowthPct != 0.0 ||
                nextFunds.ttmGrowthPct != 0.0 ||
                nextFunds.yoyGrowthPct != 0.0
            val nextFundamentalSummary = if (hasAnyFundamentalSignal) {
                com.example.domain.indicator.FundamentalScoreEngine.calculate(nextFunds).summary
            } else {
                live.fundamentalSummary.copy(
                    metrics = nextFunds,
                    fundamentalScore = cached.fsScore,
                    fundamentalRating = com.example.domain.indicator.FundamentalScoreEngine.ratingForScore(cached.fsScore)
                )
            }
            val nextMarginSummary = live.marginSummary.copy(
                score = cached.msScore,
                rating = com.example.domain.indicator.MarginScoreCalculator.ratingForScore(cached.msScore),
                opmPct = cached.opm ?: live.marginSummary.opmPct,
                npmPct = cached.npm ?: live.marginSummary.npmPct,
                ebitdaMarginPct = cached.ebitda ?: live.marginSummary.ebitdaMarginPct,
                marginDeltaPct = cached.marginDeltaPct ?: live.marginSummary.marginDeltaPct,
                hasData = true
            )
            val nextReturnSummary = live.returnSummary.copy(
                return1D = live.changePercent,
                return1W = cached.return1W ?: live.returnSummary.return1W,
                return1M = cached.return1M ?: live.returnSummary.return1M,
                return3M = cached.return3M ?: live.returnSummary.return3M,
                return6M = cached.return6M ?: live.returnSummary.return6M,
                return1Y = cached.return1Y ?: live.returnSummary.return1Y,
                return3Y = cached.return3Y ?: live.returnSummary.return3Y,
                return5Y = cached.return5Y ?: live.returnSummary.return5Y,
                returnScore = cached.rsScore,
                rating = com.example.domain.indicator.ReturnScoreCalculator.ratingForScore(cached.rsScore),
                hasAnyMultiPeriodData = listOf(
                    cached.return1W, cached.return1M, cached.return3M,
                    cached.return6M, cached.return1Y, cached.return3Y, cached.return5Y
                ).any { it != null } || live.returnSummary.hasAnyMultiPeriodData
            )
            val hasRealQoq = cached.pdfQoqPct != null ||
                cached.promoterQoqPct != null ||
                cached.fiiQoqPct != null ||
                cached.diiQoqPct != null
            val hasAllSplitQoq = cached.promoterQoqPct != null &&
                cached.fiiQoqPct != null &&
                cached.diiQoqPct != null
            val resolvedPdfQoq = when {
                cached.pdfQoqPct != null -> cached.pdfQoqPct
                hasAllSplitQoq -> (cached.promoterQoqPct ?: 0.0) + (cached.fiiQoqPct ?: 0.0) + (cached.diiQoqPct ?: 0.0)
                else -> 0.0
            }
            val nextPdf = live.shareholdingPdf ?: if (
                hasRealQoq ||
                cached.pdfLatestPct != null ||
                cached.promoterHolding != null ||
                cached.fiiHolding != null ||
                cached.diiHolding != null
            ) {
                ShareholdingPdfMetric(
                    latestPdfPct = cached.pdfLatestPct ?: 0.0,
                    previousPdfPct = (cached.pdfLatestPct ?: 0.0) - resolvedPdfQoq,
                    qoqChangePct = resolvedPdfQoq,
                    promoterLatestPct = cached.promoterHolding,
                    fiiLatestPct = cached.fiiHolding,
                    diiLatestPct = cached.diiHolding,
                    promoterQoqPct = cached.promoterQoqPct,
                    fiiQoqPct = cached.fiiQoqPct,
                    diiQoqPct = cached.diiQoqPct,
                    fetchedAtMillis = cached.evaluatedAtMillis
                )
            } else {
                null
            }
            return live.copy(
                metadata = nextMetadata,
                fundamentalSummary = nextFundamentalSummary,
                marginSummary = nextMarginSummary,
                returnSummary = nextReturnSummary,
                shareholdingPdf = nextPdf
            )
        }

        // All score calculations & rating mappings delegated exclusively to UnifiedScoreEngine

        private fun IntradayStock.toQualityFundamentalStock(
            status: String,
            evaluatedAtMillis: Long,
            lastRefreshedDate: String,
            previous: QualityFundamentalStock? = null
        ): QualityFundamentalStock {
            val funds = metadata.fundamentals
            val pdf = shareholdingPdf
            val unified = com.example.domain.indicator.UnifiedScoreEngine.compute(
                stock = this,
                fundamentalTimestampMillis = evaluatedAtMillis,
                publishToCache = false
            )
            val derivedEps = funds.peRatio.takeIf { it.isFinite() && it > 0.0 && it < 1000.0 && lastPrice > 0.0 }
                ?.let { lastPrice / it }
            val derivedShares = if (metadata.marketCapCr > 0L && lastPrice > 0.0) {
                (metadata.marketCapCr.toDouble() * 10_000_000.0) / lastPrice
            } else null

            return QualityFundamentalStock(
                symbol = normalizeSymbol(metadata.symbol),
                ticker = metadata.ticker,
                companyName = metadata.companyName,
                sector = metadata.sector,
                marketCapCr = metadata.marketCapCr,
                pe = funds.peRatio,
                eps = derivedEps ?: previous?.eps,
                sharesOutstanding = derivedShares ?: previous?.sharesOutstanding,
                roe = funds.roePct,
                roce = funds.roicPct ?: previous?.roce,
                salesGrowth = funds.salesYoyGrowthPct ?: funds.salesTtmGrowthPct ?: previous?.salesGrowth,
                profitGrowth = funds.profitYoyGrowthPct ?: funds.profitTtmGrowthPct ?: previous?.profitGrowth,
                qoqGrowthPct = funds.qoqGrowthPct,
                qoqYoyGrowthPct = funds.qoqYoyGrowthPct,
                ttmGrowthPct = funds.ttmGrowthPct,
                yoyGrowthPct = funds.yoyGrowthPct,
                opm = funds.operatingMarginPct ?: unified.msSummary.opmPct ?: previous?.opm,
                npm = funds.netMarginPct ?: unified.msSummary.npmPct ?: previous?.npm,
                ebitda = funds.ebitdaMarginPct ?: unified.msSummary.ebitdaMarginPct ?: previous?.ebitda,
                marginDeltaPct = unified.msSummary.marginDeltaPct ?: previous?.marginDeltaPct,
                promoterHolding = pdf?.promoterLatestPct ?: previous?.promoterHolding,
                fiiHolding = pdf?.fiiLatestPct ?: previous?.fiiHolding,
                diiHolding = pdf?.diiLatestPct ?: previous?.diiHolding,
                promoterQoqPct = pdf?.promoterQoqPct ?: previous?.promoterQoqPct,
                fiiQoqPct = pdf?.fiiQoqPct ?: previous?.fiiQoqPct,
                diiQoqPct = pdf?.diiQoqPct ?: previous?.diiQoqPct,
                pdfLatestPct = pdf?.latestPdfPct ?: previous?.pdfLatestPct,
                pdfQoqPct = pdf?.qoqChangePct ?: previous?.pdfQoqPct,
                return1W = unified.rsSummary.return1W ?: previous?.return1W,
                return1M = unified.rsSummary.return1M ?: previous?.return1M,
                return3M = unified.rsSummary.return3M ?: previous?.return3M,
                return6M = unified.rsSummary.return6M ?: previous?.return6M,
                return1Y = unified.rsSummary.return1Y ?: previous?.return1Y,
                return3Y = unified.rsSummary.return3Y ?: previous?.return3Y,
                return5Y = unified.rsSummary.return5Y ?: previous?.return5Y,
                fsScore = unified.fsScore,
                rsScore = unified.rsSummary.returnScore,
                msScore = unified.msSummary.score,
                ssScore = unified.ssScore ?: previous?.ssScore,
                lastRefreshedDate = lastRefreshedDate,
                evaluatedAtMillis = evaluatedAtMillis,
                status = status,
                opProfitQoqPct = funds.ebitdaQoqGrowthPct ?: previous?.opProfitQoqPct,
                opProfitQoyPct = funds.ebitdaQoqYoyGrowthPct ?: previous?.opProfitQoyPct,
                opProfitTtmPct = funds.ebitdaTtmGrowthPct ?: previous?.opProfitTtmPct,
                opProfitYoyPct = funds.ebitdaYoyGrowthPct ?: previous?.opProfitYoyPct,
                patQoqPct = funds.profitQoqGrowthPct ?: previous?.patQoqPct,
                patQoyPct = funds.profitQoqYoyGrowthPct ?: previous?.patQoyPct,
                patTtmPct = funds.profitTtmGrowthPct ?: previous?.patTtmPct,
                patYoyPct = funds.profitYoyGrowthPct ?: previous?.patYoyPct,
                growthBackfilledAtMillis = previous?.growthBackfilledAtMillis ?: 0L,
                cagr3Y = Return3YBackfillEngine.computeCagr3Y(unified.rsSummary.return3Y ?: previous?.return3Y)
                    ?: previous?.cagr3Y,
                perf3YBackfilledAtMillis = previous?.perf3YBackfilledAtMillis ?: 0L,
                shareholdingBackfilledAtMillis = previous?.shareholdingBackfilledAtMillis ?: 0L
            )
        }

        private fun createRemoteStubEntry(
            symbol: String,
            ticker: String,
            scanDate: String,
            evaluatedAtMillis: Long
        ): QualityFundamentalStock = QualityFundamentalStock(
            symbol = symbol,
            ticker = ticker,
            companyName = ticker,
            sector = "",
            marketCapCr = 0L,
            pe = 0.0,
            eps = null,
            sharesOutstanding = null,
            roe = 0.0,
            roce = null,
            salesGrowth = null,
            profitGrowth = null,
            qoqGrowthPct = 0.0,
            qoqYoyGrowthPct = 0.0,
            ttmGrowthPct = 0.0,
            yoyGrowthPct = 0.0,
            opm = null,
            npm = null,
            ebitda = null,
            marginDeltaPct = null,
            promoterHolding = null,
            fiiHolding = null,
            diiHolding = null,
            promoterQoqPct = null,
            fiiQoqPct = null,
            diiQoqPct = null,
            pdfLatestPct = null,
            pdfQoqPct = null,
            return1W = null,
            return1M = null,
            return3M = null,
            return6M = null,
            return1Y = null,
            return3Y = null,
            return5Y = null,
            fsScore = 50,
            rsScore = 50,
            msScore = 50,
            ssScore = null,
            lastRefreshedDate = scanDate,
            evaluatedAtMillis = evaluatedAtMillis,
            status = QualityStockStatus.ACTIVE
        )

        fun resolveMasterScreener(savedScreeners: List<SavedScreener>): SavedScreener =
            savedScreeners.firstOrNull { it.id == MASTER_QUALITY_SCREENER_ID || it.isSystemMaster }
                ?: defaultMasterQualityScreener()
    }
}
