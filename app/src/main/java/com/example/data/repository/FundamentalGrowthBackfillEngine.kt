package com.example.data.repository

import android.util.Log
import com.example.data.local.QualityFundamentalStock
import com.example.data.local.QualityFundamentalStockDao
import com.example.data.model.FundamentalData
import com.example.data.network.FinancialFundamentalService
import com.example.data.remote.DataFreshnessPolicy
import com.example.data.remote.NetworkModule
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.indicator.FundamentalScoreEngine
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.FinancialPeriodPoint
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.IntradayStock
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Lightweight primary + fallback backfill engine for the 4 commonly blank Fundamental Score (FS) cells:
 * `opProfitQoyPct`, `opProfitTtmPct`, `opProfitYoyPct`, and `patTtmPct` (plus companion `opProfitQoqPct`
 * and `patQoq/Qoy/YoyPct` when available).
 *
 * Strict guarantees:
 * 1. Targets ONLY `ACTIVE` [QualityFundamentalStock] rows missing at least one of the 4 target cells.
 * 2. Priority order:
 *    - Tier 1: Local derivation (0 network bytes — cached [FundamentalData] & live [IntradayStock] metrics).
 *    - Tier 2: Yahoo Finance `quoteSummary` (`incomeStatementHistory`, `incomeStatementHistoryQuarterly`).
 *    - Tier 3: Screener.in Quarterly/P&L backup via [FinancialFundamentalService.fetchVerifiedFundamentals].
 * 3. NEVER overwrites a valid non-null value with `null`.
 * 4. Network tiers strictly respect daily TTL (24h / IST day) and skip execution during market hours.
 * 5. Runs strictly on [Dispatchers.IO]; score recalculation runs in one batched [Dispatchers.Default] pass.
 */
object FundamentalGrowthBackfillEngine {

    private const val TAG = "GrowthBackfillEngine"
    private const val CRUMB_TTL_MS = 30L * 60L * 1000L
    private const val DAILY_TTL_MS = DataFreshnessPolicy.TIER_4_QUARTERLY_TTL_MS
    private const val MAX_NETWORK_SYMBOLS_PER_RUN = 120
    private const val YAHOO_UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val runMutex = Mutex()
    private val crumbMutex = Mutex()
    private val yahooSemaphore = Semaphore(4)

    @Volatile
    private var cachedCrumb: String? = null

    @Volatile
    private var cachedCrumbAtMillis: Long = 0L

    private val cookieStore = ConcurrentHashMap<String, List<Cookie>>()

    private val httpClient: OkHttpClient by lazy {
        NetworkModule.newSharedClientBuilder()
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    if (cookies.isNotEmpty()) {
                        cookieStore[url.host] = cookies
                    }
                }

                override fun loadForRequest(url: HttpUrl): List<Cookie> {
                    val host = url.host
                    return cookieStore.entries
                        .filter { host == it.key || host.endsWith(".${it.key}") }
                        .flatMap { it.value }
                }
            })
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    data class GrowthPatch(
        val opProfitQoqPct: Double? = null,
        val opProfitQoyPct: Double? = null,
        val opProfitTtmPct: Double? = null,
        val opProfitYoyPct: Double? = null,
        val patQoqPct: Double? = null,
        val patQoyPct: Double? = null,
        val patTtmPct: Double? = null,
        val patYoyPct: Double? = null
    ) {
        fun hasAnyValue(): Boolean =
            opProfitQoqPct != null ||
                opProfitQoyPct != null ||
                opProfitTtmPct != null ||
                opProfitYoyPct != null ||
                patQoqPct != null ||
                patQoyPct != null ||
                patTtmPct != null ||
                patYoyPct != null
    }

    internal fun needsAnyTargetCell(row: QualityFundamentalStock): Boolean =
        row.opProfitQoyPct == null ||
            row.opProfitTtmPct == null ||
            row.opProfitYoyPct == null ||
            row.patTtmPct == null

    internal fun needsNetworkBackfill(
        row: QualityFundamentalStock,
        nowMillis: Long,
        todayIst: String = MasterQualityRepository.formatIstDate(nowMillis)
    ): Boolean {
        if (!needsAnyTargetCell(row)) return false
        val lastBackfill = row.growthBackfilledAtMillis
        if (lastBackfill <= 0L) return true
        val elapsed = nowMillis - lastBackfill
        if (elapsed >= DAILY_TTL_MS) return true
        return MasterQualityRepository.formatIstDate(lastBackfill) != todayIst
    }

    /**
     * Merges only non-null candidate values into `null` fields of [row].
     * Never overwrites an existing valid finite value with `null` or another value.
     */
    internal fun mergeMissingCells(
        row: QualityFundamentalStock,
        patch: GrowthPatch
    ): QualityFundamentalStock {
        fun Double?.valid(): Double? = this?.takeIf { it.isFinite() }
        return row.copy(
            opProfitQoqPct = row.opProfitQoqPct.valid() ?: patch.opProfitQoqPct.valid(),
            opProfitQoyPct = row.opProfitQoyPct.valid() ?: patch.opProfitQoyPct.valid(),
            opProfitTtmPct = row.opProfitTtmPct.valid() ?: patch.opProfitTtmPct.valid(),
            opProfitYoyPct = row.opProfitYoyPct.valid() ?: patch.opProfitYoyPct.valid(),
            patQoqPct = row.patQoqPct.valid() ?: patch.patQoqPct.valid(),
            patQoyPct = row.patQoyPct.valid() ?: patch.patQoyPct.valid(),
            patTtmPct = row.patTtmPct.valid() ?: patch.patTtmPct.valid(),
            patYoyPct = row.patYoyPct.valid() ?: patch.patYoyPct.valid()
        )
    }

    internal fun patchFromFundamentalData(data: FundamentalData?): GrowthPatch? {
        if (data == null || data.growthBreakdown.isEmpty()) return null
        val opRow = data.growthBreakdown.firstOrNull {
            it.metricName.equals("Operating Profit", ignoreCase = true) ||
                it.metricName.equals("EBITDA", ignoreCase = true)
        }
        val patRow = data.growthBreakdown.firstOrNull {
            it.metricName.equals("PAT", ignoreCase = true) ||
                it.metricName.equals("Net Profit", ignoreCase = true)
        }
        val patch = GrowthPatch(
            opProfitQoqPct = opRow?.qoq?.rawPercentage?.takeIf { it.isFinite() },
            opProfitQoyPct = opRow?.quarterlyYoY?.rawPercentage?.takeIf { it.isFinite() },
            opProfitTtmPct = opRow?.ttmYoY?.rawPercentage?.takeIf { it.isFinite() },
            opProfitYoyPct = opRow?.yoy?.rawPercentage?.takeIf { it.isFinite() },
            patQoqPct = patRow?.qoq?.rawPercentage?.takeIf { it.isFinite() },
            patQoyPct = patRow?.quarterlyYoY?.rawPercentage?.takeIf { it.isFinite() },
            patTtmPct = patRow?.ttmYoY?.rawPercentage?.takeIf { it.isFinite() },
            patYoyPct = patRow?.yoy?.rawPercentage?.takeIf { it.isFinite() }
        )
        return patch.takeIf { it.hasAnyValue() }
    }

    internal fun patchFromMetrics(metrics: FundamentalMetrics?): GrowthPatch? {
        if (metrics == null) return null
        val patch = GrowthPatch(
            opProfitQoqPct = metrics.ebitdaQoqGrowthPct?.takeIf { it.isFinite() },
            opProfitQoyPct = metrics.ebitdaQoqYoyGrowthPct?.takeIf { it.isFinite() },
            opProfitTtmPct = metrics.ebitdaTtmGrowthPct?.takeIf { it.isFinite() },
            opProfitYoyPct = metrics.ebitdaYoyGrowthPct?.takeIf { it.isFinite() },
            patQoqPct = metrics.profitQoqGrowthPct?.takeIf { it.isFinite() },
            patQoyPct = metrics.profitQoqYoyGrowthPct?.takeIf { it.isFinite() },
            patTtmPct = metrics.profitTtmGrowthPct?.takeIf { it.isFinite() },
            patYoyPct = metrics.profitYoyGrowthPct?.takeIf { it.isFinite() }
        )
        return patch.takeIf { it.hasAnyValue() }
    }

    /**
     * Derives QOQ, QOY, TTM, and YOY % growth from raw Yahoo income statement series using
     * `(current - prev) / abs(prev) * 100`. Falls back to annual FY YoY for TTM only if
     * trailing 8-quarter series is unavailable.
     */
    internal fun computeGrowthFromSeries(
        annualOperatingIncome: List<FinancialPeriodPoint>,
        quarterlyOperatingIncome: List<FinancialPeriodPoint>,
        annualNetIncome: List<FinancialPeriodPoint>,
        quarterlyNetIncome: List<FinancialPeriodPoint>
    ): GrowthPatch {
        val opRow = FinancialAnalysisCalculator.buildPnlGrowthRow(
            metricName = "Operating Profit",
            annualSeries = annualOperatingIncome,
            quarterlySeries = quarterlyOperatingIncome
        )
        val patRow = FinancialAnalysisCalculator.buildPnlGrowthRow(
            metricName = "PAT",
            annualSeries = annualNetIncome,
            quarterlySeries = quarterlyNetIncome
        )
        return GrowthPatch(
            opProfitQoqPct = opRow.qoqPct?.takeIf { it.isFinite() },
            opProfitQoyPct = opRow.qoyPct?.takeIf { it.isFinite() },
            opProfitTtmPct = (opRow.ttmYoyPct ?: opRow.yoyPct)?.takeIf { it.isFinite() },
            opProfitYoyPct = opRow.yoyPct?.takeIf { it.isFinite() },
            patQoqPct = patRow.qoqPct?.takeIf { it.isFinite() },
            patQoyPct = patRow.qoyPct?.takeIf { it.isFinite() },
            patTtmPct = (patRow.ttmYoyPct ?: patRow.yoyPct)?.takeIf { it.isFinite() },
            patYoyPct = patRow.yoyPct?.takeIf { it.isFinite() }
        )
    }

    /**
     * Runs the 3-tier backfill pass for `ACTIVE` [QualityFundamentalStock] rows missing any of
     * `opProfitQoyPct`, `opProfitTtmPct`, `opProfitYoyPct`, or `patTtmPct`.
     *
     * @param allowNetwork If `false`, executes Tier 1 local derivation only (0 network bytes).
     *                     Even when `true`, network calls are automatically skipped during live market hours.
     * @return Number of rows updated in Room.
     */
    suspend fun backfillMissingGrowthCells(
        dao: QualityFundamentalStockDao,
        liveStocks: List<IntradayStock>,
        allowNetwork: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): Int = withContext(Dispatchers.IO) {
        if (!runMutex.tryLock()) return@withContext 0
        try {
            val activeRows = runCatching { dao.getActive() }.getOrDefault(emptyList())
            if (activeRows.isEmpty()) return@withContext 0

            val todayIst = MasterQualityRepository.formatIstDate(nowMillis)
            val isMarketOpen = MarketHoursUtil.isIndianMarketOpen(nowMillis)
            val canUseNetwork = allowNetwork && !isMarketOpen

            val liveBySymbol = HashMap<String, IntradayStock>(liveStocks.size * 2)
            for (stock in liveStocks) {
                liveBySymbol[MasterQualityRepository.normalizeSymbol(stock.metadata.symbol)] = stock
            }

            // Tier 1: Local derivation (0 network bytes) — always runs
            val workingRows = LinkedHashMap<String, QualityFundamentalStock>(activeRows.size)
            val dirtySymbols = LinkedHashSet<String>()
            val networkCandidates = ArrayList<QualityFundamentalStock>()

            for (row in activeRows) {
                var current = row
                val norm = MasterQualityRepository.normalizeSymbol(row.symbol)
                if (needsAnyTargetCell(current)) {
                    val live = liveBySymbol[norm]
                    patchFromMetrics(live?.fundamentalSummary?.metrics)?.let { patch ->
                        current = mergeMissingCells(current, patch)
                    }
                    patchFromMetrics(live?.metadata?.fundamentals)?.let { patch ->
                        current = mergeMissingCells(current, patch)
                    }
                    patchFromFundamentalData(
                        FinancialFundamentalService.getCachedVerifiedFundamentals(row.ticker)
                    )?.let { patch ->
                        current = mergeMissingCells(current, patch)
                    }
                }
                if (current != row) {
                    dirtySymbols.add(norm)
                }
                workingRows[norm] = current
                if (canUseNetwork && needsNetworkBackfill(current, nowMillis, todayIst)) {
                    networkCandidates.add(current)
                }
            }

            // Tier 2 (Yahoo Finance quoteSummary) & Tier 3 (Screener.in backup) — off market hours only
            if (networkCandidates.isNotEmpty()) {
                val batch = networkCandidates
                    .sortedByDescending { it.marketCapCr }
                    .take(MAX_NETWORK_SYMBOLS_PER_RUN)

                val results = coroutineScope {
                    batch.map { target ->
                        async(Dispatchers.IO) {
                            var updated = target
                            val yahooPatch = fetchYahooIncomeStatementPatch(target.symbol)
                            if (yahooPatch != null && yahooPatch.hasAnyValue()) {
                                updated = mergeMissingCells(updated, yahooPatch)
                            }
                            if (needsAnyTargetCell(updated)) {
                                val screenerData = runCatching {
                                    FinancialFundamentalService.fetchVerifiedFundamentals(target.ticker)
                                }.getOrNull()
                                patchFromFundamentalData(screenerData)?.let { patch ->
                                    updated = mergeMissingCells(updated, patch)
                                }
                            }
                            updated.copy(growthBackfilledAtMillis = nowMillis)
                        }
                    }.awaitAll()
                }

                for (res in results) {
                    val norm = MasterQualityRepository.normalizeSymbol(res.symbol)
                    workingRows[norm] = res
                    dirtySymbols.add(norm)
                }
            }

            if (dirtySymbols.isEmpty()) return@withContext 0

            val updatedEntities = ArrayList<QualityFundamentalStock>(dirtySymbols.size)
            val liveStocksToRecompute = ArrayList<IntradayStock>(dirtySymbols.size)

            for (norm in dirtySymbols) {
                val row = workingRows[norm] ?: continue
                val live = liveBySymbol[norm]
                val mergedFunds = buildMergedFundamentals(row, live)
                val fsResult = FundamentalScoreEngine.calculate(mergedFunds)
                updatedEntities.add(row.copy(fsScore = fsResult.score))
                if (live != null) {
                    liveStocksToRecompute.add(
                        live.copy(
                            metadata = live.metadata.copy(fundamentals = mergedFunds),
                            fundamentalSummary = fsResult.summary
                        )
                    )
                }
            }

            updatedEntities.chunked(200).forEach { chunk ->
                dao.upsertAll(chunk)
            }

            // Single batched UnifiedScoreEngine pass on Dispatchers.Default so FS & TOT stay aligned
            if (liveStocksToRecompute.isNotEmpty()) {
                withContext(Dispatchers.Default) {
                    UnifiedScoreEngine.computeBatch(liveStocksToRecompute)
                }
            }

            Log.i(
                TAG,
                "Backfilled ${updatedEntities.size} Master Quality rows (network=${canUseNetwork}, candidates=${networkCandidates.size})"
            )
            updatedEntities.size
        } finally {
            runMutex.unlock()
        }
    }

    private fun buildMergedFundamentals(
        row: QualityFundamentalStock,
        live: IntradayStock?
    ): FundamentalMetrics {
        val base = live?.metadata?.fundamentals
        return if (base != null) {
            base.copy(
                peRatio = row.pe.takeIf { it.isFinite() && it > 0.0 } ?: base.peRatio,
                roePct = row.roe.takeIf { it.isFinite() } ?: base.roePct,
                roicPct = row.roce ?: base.roicPct,
                qoqGrowthPct = row.qoqGrowthPct,
                qoqYoyGrowthPct = row.qoqYoyGrowthPct,
                ttmGrowthPct = row.ttmGrowthPct,
                yoyGrowthPct = row.yoyGrowthPct,
                salesYoyGrowthPct = row.salesGrowth ?: base.salesYoyGrowthPct,
                profitQoqGrowthPct = row.patQoqPct ?: base.profitQoqGrowthPct,
                profitQoqYoyGrowthPct = row.patQoyPct ?: base.profitQoqYoyGrowthPct,
                profitTtmGrowthPct = row.patTtmPct ?: base.profitTtmGrowthPct,
                profitYoyGrowthPct = row.patYoyPct ?: row.profitGrowth ?: base.profitYoyGrowthPct,
                ebitdaQoqGrowthPct = row.opProfitQoqPct ?: base.ebitdaQoqGrowthPct,
                ebitdaQoqYoyGrowthPct = row.opProfitQoyPct ?: base.ebitdaQoqYoyGrowthPct,
                ebitdaTtmGrowthPct = row.opProfitTtmPct ?: base.ebitdaTtmGrowthPct,
                ebitdaYoyGrowthPct = row.opProfitYoyPct ?: base.ebitdaYoyGrowthPct,
                operatingMarginPct = row.opm ?: base.operatingMarginPct,
                netMarginPct = row.npm ?: base.netMarginPct,
                ebitdaMarginPct = row.ebitda ?: base.ebitdaMarginPct
            )
        } else {
            FundamentalMetrics(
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
    }

    private suspend fun fetchYahooIncomeStatementPatch(symbol: String): GrowthPatch? {
        val normalized = symbol.trim().uppercase(Locale.US).let { s ->
            when {
                s.endsWith(".NS") || s.endsWith(".BO") -> s
                else -> "$s.NS"
            }
        }
        val encoded = URLEncoder.encode(normalized, "UTF-8")
        val modules = "incomeStatementHistory,incomeStatementHistoryQuarterly"
        return yahooSemaphore.withPermit {
            val directUrl = "https://query2.finance.yahoo.com/v10/finance/quoteSummary/$encoded?modules=$modules"
            val directBody = executeGet(directUrl)
            val parsedDirect = directBody?.let {
                runCatching { StockEnrichmentRepository.parseYahooQuoteSummaryJson(it) }.getOrNull()
            }
            val parsed = parsedDirect ?: run {
                val crumb = ensureYahooCrumb() ?: return@withPermit null
                val crumbUrl = "https://query1.finance.yahoo.com/v10/finance/quoteSummary/$encoded?modules=$modules&crumb=${URLEncoder.encode(crumb, "UTF-8")}"
                val crumbBody = executeGet(crumbUrl) ?: return@withPermit null
                runCatching { StockEnrichmentRepository.parseYahooQuoteSummaryJson(crumbBody) }.getOrNull()
            } ?: return@withPermit null

            val series = parsed.supplementalSeries
            val patch = computeGrowthFromSeries(
                annualOperatingIncome = series["annualOperatingIncome"].orEmpty(),
                quarterlyOperatingIncome = series["quarterlyOperatingIncome"].orEmpty(),
                annualNetIncome = series["annualNetIncome"].orEmpty(),
                quarterlyNetIncome = series["quarterlyNetIncome"].orEmpty()
            )
            patch.takeIf { it.hasAnyValue() }
        }
    }

    private suspend fun ensureYahooCrumb(): String? {
        val now = System.currentTimeMillis()
        cachedCrumb?.takeIf { now - cachedCrumbAtMillis < CRUMB_TTL_MS }?.let { return it }
        return crumbMutex.withLock {
            val recheck = cachedCrumb?.takeIf { System.currentTimeMillis() - cachedCrumbAtMillis < CRUMB_TTL_MS }
            if (recheck != null) return@withLock recheck
            runCatching {
                executeGet("https://fc.yahoo.com")
                val crumb = executeGet("https://query1.finance.yahoo.com/v1/test/getcrumb")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.startsWith("<") }
                if (crumb != null) {
                    cachedCrumb = crumb
                    cachedCrumbAtMillis = System.currentTimeMillis()
                }
                crumb
            }.getOrNull()
        }
    }

    private fun executeGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", YAHOO_UA)
            .header("Accept", "application/json,text/plain,*/*")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            resp.body?.string()
        }
    }.getOrNull()
}
