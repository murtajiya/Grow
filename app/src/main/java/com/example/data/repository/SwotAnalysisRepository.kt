package com.example.data.repository

import com.example.data.local.SwotCacheStore
import com.example.data.remote.PortfolioAiRepository
import com.example.data.remote.StockSwotAiService
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.model.CorporateAnnouncement
import com.example.domain.model.IntradayStock
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.StockDeepFinancialData
import com.example.domain.model.StockSwotAnalysis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class SwotLoadOutcome(
    val analysis: StockSwotAnalysis,
    val isFromCache: Boolean,
    val deepData: StockDeepFinancialData? = null,
    val newsSummary: NewsSentimentSummary? = null,
    val announcements: List<CorporateAnnouncement> = emptyList()
)

/**
 * Shared SWOT analysis engine reused across Portfolio, Screener, and Watchlist.
 *
 * - Normalizes NSE/BSE dual-listed companies onto a single canonical key so duplicate
 *   SWOT analyses are never generated or stored.
 * - Persists analyses locally and serves cached results immediately unless the user
 *   requests a refresh, the TTL expires, or sufficiently new financial/corporate data arrives.
 * - Coalesces concurrent requests for the same company.
 */
class SwotAnalysisRepository(
    private val enrichmentRepository: StockEnrichmentRepository = StockEnrichmentRepository(),
    private val swotAiService: StockSwotAiService = PortfolioAiRepository(),
    private val cacheStore: SwotCacheStore = SwotCacheStore.inMemory(),
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Result<SwotLoadOutcome>>>()

    fun observeCachedSwotMap(): StateFlow<Map<String, StockSwotAnalysis>> = cacheStore.entries

    suspend fun preloadCache() {
        cacheStore.ensureLoaded()
    }

    suspend fun getCachedSwot(symbol: String, companyName: String? = null): StockSwotAnalysis? {
        val key = canonicalKeyForSymbol(symbol, companyName)
        return cacheStore.get(key)
    }

    fun getMemoryCachedSwot(symbol: String, companyName: String? = null): StockSwotAnalysis? {
        val key = canonicalKeyForSymbol(symbol, companyName)
        return cacheStore.getMemoryCached(key)
    }

    suspend fun getOrGenerateSwot(
        stock: IntradayStock,
        existingDeepData: StockDeepFinancialData? = null,
        existingNews: NewsSentimentSummary? = null,
        forceRefresh: Boolean = false
    ): Result<SwotLoadOutcome> {
        val canonicalKey = canonicalKeyForStock(stock)
        cacheStore.ensureLoaded()

        if (!forceRefresh) {
            inFlight[canonicalKey]?.let { existingJob ->
                return existingJob.await()
            }
        }

        val deferred = CompletableDeferred<Result<SwotLoadOutcome>>()
        val previous = inFlight.putIfAbsent(canonicalKey, deferred)
        if (previous != null) {
            return previous.await()
        }

        try {
            val result = executeSwotPipeline(
                canonicalKey = canonicalKey,
                stock = stock,
                existingDeepData = existingDeepData,
                existingNews = existingNews,
                forceRefresh = forceRefresh
            )
            deferred.complete(result)
            return result
        } catch (e: CancellationException) {
            deferred.cancel(e)
            throw e
        } catch (e: Exception) {
            val failure = Result.failure<SwotLoadOutcome>(e)
            deferred.complete(failure)
            return failure
        } finally {
            inFlight.remove(canonicalKey, deferred)
        }
    }

    private suspend fun executeSwotPipeline(
        canonicalKey: String,
        stock: IntradayStock,
        existingDeepData: StockDeepFinancialData?,
        existingNews: NewsSentimentSummary?,
        forceRefresh: Boolean
    ): Result<SwotLoadOutcome> = coroutineScope {
        val now = clockMillis()
        val cached = cacheStore.get(canonicalKey)
        val symbol = stock.metadata.symbol

        if (cached != null &&
            !forceRefresh &&
            !com.example.data.remote.DataFreshnessPolicy.shouldFetch(
                symbol = canonicalKey,
                tier = com.example.data.remote.DataTier.TIER_5_SWOT,
                nowMillis = now,
                lastFetchedOverride = cached.analyzedAtMillis
            )
        ) {
            return@coroutineScope Result.success(
                SwotLoadOutcome(
                    analysis = cached,
                    isFromCache = true,
                    deepData = existingDeepData,
                    newsSummary = existingNews
                )
            )
        }

        val quotaCooldownMsg = PortfolioAiRepository.quotaCooldownMessageOrNull(now)
        if (quotaCooldownMsg != null) {
            if (cached != null) {
                return@coroutineScope Result.success(
                    SwotLoadOutcome(
                        analysis = cached,
                        isFromCache = true,
                        deepData = existingDeepData,
                        newsSummary = existingNews
                    )
                )
            }
            return@coroutineScope Result.failure(IllegalStateException(quotaCooldownMsg))
        }

        val deepDeferred = async {
            if (!forceRefresh && existingDeepData != null) {
                existingDeepData
            } else {
                runCatching {
                    enrichmentRepository.fetchDeepFinancialData(
                        symbol = symbol,
                        baseStock = stock,
                        forceRefresh = forceRefresh
                    )
                }.getOrNull() ?: existingDeepData
            }
        }
        val newsDeferred = async {
            if (!forceRefresh && existingNews != null && existingNews.articles.isNotEmpty()) {
                existingNews
            } else {
                runCatching {
                    enrichmentRepository.fetchCompanyNews(
                        symbol = symbol,
                        companyName = stock.metadata.companyName,
                        forceRefresh = forceRefresh
                    )
                }.getOrNull() ?: existingNews
            }
        }
        val announcementsDeferred = async {
            runCatching {
                enrichmentRepository.fetchCorporateAnnouncements(
                    symbol = symbol,
                    forceRefresh = forceRefresh
                )
            }.getOrDefault(emptyList())
        }

        val deepData = deepDeferred.await()
        val newsSummary = newsDeferred.await()
        val announcements = announcementsDeferred.await()

        val currentFingerprint = computeFinancialFingerprint(
            canonicalKey = canonicalKey,
            stock = stock,
            deepData = deepData,
            announcements = announcements,
            newsSummary = newsSummary
        )

        if (cached != null &&
            !forceRefresh &&
            cached.dataFingerprint == currentFingerprint &&
            (now - cached.analyzedAtMillis) < SWOT_CACHE_TTL_MS
        ) {
            return@coroutineScope Result.success(
                SwotLoadOutcome(
                    analysis = cached,
                    isFromCache = true,
                    deepData = deepData,
                    newsSummary = newsSummary,
                    announcements = announcements
                )
            )
        }

        val sourceReferences = buildVerifiedSourceReferences(
            stock = stock,
            deepData = deepData,
            newsSummary = newsSummary,
            announcements = announcements
        )

        val generatedResult = swotAiService.analyzeStockSwot(
            stock = stock,
            deepData = deepData,
            newsSummary = newsSummary,
            announcements = announcements,
            sourceReferences = sourceReferences,
            dataFingerprint = currentFingerprint,
            canonicalKey = canonicalKey
        )

        generatedResult.fold(
            onSuccess = { analysis ->
                cacheStore.put(analysis)
                com.example.data.remote.DataFreshnessPolicy.markFetched(
                    symbol = canonicalKey,
                    tier = com.example.data.remote.DataTier.TIER_5_SWOT,
                    fetchedAtMillis = analysis.analyzedAtMillis
                )
                Result.success(
                    SwotLoadOutcome(
                        analysis = analysis,
                        isFromCache = false,
                        deepData = deepData,
                        newsSummary = newsSummary,
                        announcements = announcements
                    )
                )
            },
            onFailure = { error ->
                Result.failure(error)
            }
        )
    }

    companion object {
        internal const val SWOT_CACHE_TTL_MS = com.example.data.remote.DataFreshnessPolicy.TIER_5_SWOT_TTL_MS

        fun canonicalKeyForStock(stock: IntradayStock): String {
            return canonicalKeyForSymbol(
                symbol = stock.metadata.symbol,
                companyName = stock.metadata.companyName,
                tickerHint = stock.metadata.ticker
            )
        }

        fun canonicalKeyForSymbol(
            symbol: String,
            companyName: String? = null,
            tickerHint: String? = null
        ): String {
            val ticker = ExchangeDeduplicator.normalizeTicker(
                tickerHint ?: symbol,
                symbol
            )
            if (ticker.isNotEmpty() && !ticker.all { it.isDigit() }) {
                return ticker
            }
            val companyKey = companyName?.let { ExchangeDeduplicator.normalizeCompanyKey(it) }.orEmpty()
            return companyKey.ifEmpty {
                ticker.ifEmpty { symbol.trim().uppercase(Locale.US) }
            }
        }

        /**
         * Produces a deterministic signature of fundamental statements, ratios, shareholding,
         * and latest exchange corporate announcements so intraday price ticks do not invalidate
         * cached SWOT results, while new quarterly results, shareholding updates, or new filings do.
         */
        fun computeFinancialFingerprint(
            canonicalKey: String,
            stock: IntradayStock,
            deepData: StockDeepFinancialData?,
            announcements: List<CorporateAnnouncement>,
            newsSummary: NewsSentimentSummary? = null
        ): String {
            fun r1(v: Double?): String = v?.takeIf { it.isFinite() }?.let { (it * 10.0).roundToInt().toString() } ?: "NA"
            val fm = stock.fundamentalSummary.metrics
            val pnlPart = deepData?.pnlGrowthRows?.joinToString(";") { row ->
                "${row.metricName}:${r1(row.qoqPct)},${r1(row.qoyPct)},${r1(row.ttmYoyPct)},${r1(row.cagr3YPct)},${r1(row.cagr5YPct)}"
            } ?: "FS:${stock.fundamentalSummary.fundamentalScore}:${r1(fm.qoqGrowthPct)}:${r1(fm.qoqYoyGrowthPct)}:${r1(fm.ttmGrowthPct)}:${r1(fm.yoyGrowthPct)}"

            val m = deepData?.metrics
            val ratiosPart = if (m != null) {
                "R:${r1(m.opmPct)},${r1(m.roePct)},${r1(m.rocePct)},${r1(m.debtToEquity)},${r1(m.epsTtm)},${r1(m.npmPct)}"
            } else {
                "R:${r1(fm.operatingMarginPct)},${r1(fm.roePct)},${r1(fm.roicPct)},${r1(fm.debtToEquity)},${r1(fm.netMarginPct)}"
            }

            val sh = deepData?.shareholding
            val shPart = if (sh != null) {
                val rows = sh.rows.joinToString(",") { "${it.holderGroup}=${r1(it.latestPct)}" }
                "SH:${sh.latestQuarterLabel.orEmpty()}:$rows"
            } else {
                "SH:NA"
            }

            val annLatest = announcements.firstOrNull()?.let { "${it.dateText}|${it.category}|${it.title.take(64)}" } ?: "ANN:NA"
            val newsPart = newsSummary?.let { ns ->
                val latestTitle = ns.articles.firstOrNull()?.title?.take(64).orEmpty()
                "NEWS:${ns.overallSentiment.name}:$latestTitle"
            } ?: "NEWS:NA"
            val tsBand = (stock.technicals.technicalScore / 10) * 10
            val tsPart = "TS:${stock.technicals.technicalRating.name}:$tsBand"

            val raw = "$canonicalKey|FS=${stock.fundamentalSummary.fundamentalScore}|$tsPart|$pnlPart|$ratiosPart|$shPart|$annLatest|$newsPart"
            return "${raw.hashCode()}_${raw.length}"
        }

        fun buildVerifiedSourceReferences(
            stock: IntradayStock,
            deepData: StockDeepFinancialData?,
            newsSummary: NewsSentimentSummary?,
            announcements: List<CorporateAnnouncement>
        ): List<String> = buildList {
            val note = deepData?.sourceNote.orEmpty()
            if (note.contains("TradingView", ignoreCase = true)) {
                add("TradingView India Fundamentals")
            }
            if (note.contains("Yahoo Fundamentals", ignoreCase = true)) {
                add("Yahoo Quarterly & Annual Statements")
            }
            if (note.contains("NSE Shareholding", ignoreCase = true)) {
                add("NSE Shareholding Filings")
            } else if (note.contains("Yahoo Holders", ignoreCase = true)) {
                add("Yahoo Institutional Holdings")
            }
            if (announcements.isNotEmpty()) {
                add("NSE Corporate Announcements (${announcements.size})")
            }
            if (newsSummary != null && newsSummary.articles.isNotEmpty()) {
                add("Company News (${newsSummary.articles.size} headlines)")
            }
            if (isEmpty()) {
                add("${stock.metadata.exchange} Live Quote & 16-Point FS")
            }
            add("Google Gemini AI (Free Tier)")
        }
    }
}
