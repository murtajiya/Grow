package com.example.data.repository

import android.content.Context
import android.util.Log
import android.util.Xml
import com.example.data.remote.DataFreshnessPolicy
import com.example.data.remote.DataTier
import com.example.data.remote.NetworkModule
import com.example.data.remote.NewsSentimentRepository
import com.example.data.remote.ScannerColumns
import com.example.data.remote.TradingViewScanRequest
import com.example.data.remote.TradingViewScannerApi
import com.example.data.remote.TradingViewSymbols
import com.example.data.remote.YahooFinanceApi
import com.example.data.remote.YahooNewsItem
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.indicator.MultiTimeframeTechnicalCalculator
import com.example.domain.indicator.NewsSentimentAnalyzer
import com.example.domain.model.CorporateAnnouncement
import com.example.domain.model.FinancialPeriodPoint
import com.example.domain.model.IntradayStock
import com.example.domain.model.NewsFeedSourceType
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.NewsSentimentUiState
import com.example.domain.model.OtherFinancialMetrics
import com.example.domain.model.PeerValuationSnapshot
import com.example.domain.model.PnlGrowthRow
import com.example.domain.model.ShareholdingPatternData
import com.example.domain.model.ShareholdingPdfMetric
import com.example.domain.model.ShareholdingRow
import com.example.domain.model.StockDeepFinancialData
import com.example.domain.model.StockNewsArticle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal data class ParsedYahooTimeseries(
    val seriesByType: Map<String, List<FinancialPeriodPoint>>
)

internal data class ParsedYahooQuoteStats(
    val peRatio: Double? = null,
    val pbRatio: Double? = null,
    val roePct: Double? = null,
    val opmPct: Double? = null,
    val npmPct: Double? = null,
    val ebitdaCr: Double? = null,
    val totalRevenueCr: Double? = null,
    val ebitdaMarginPct: Double? = null,
    val evToEbitda: Double? = null,
    val debtToEquity: Double? = null,
    val currentRatio: Double? = null,
    val epsTtm: Double? = null,
    val dividendYieldPct: Double? = null,
    val insidersHeldPct: Double? = null,
    val institutionsHeldPct: Double? = null,
    val beta: Double? = null,
    val supplementalSeries: Map<String, List<FinancialPeriodPoint>> = emptyMap(),
    val recommendationKey: String? = null,
    val recommendationMean: Double? = null,
    val targetMeanPrice: Double? = null,
    val numberOfAnalystOpinions: Int = 0,
    val recStrongBuy: Int = 0,
    val recBuy: Int = 0,
    val recHold: Int = 0,
    val recSell: Int = 0,
    val recStrongSell: Int = 0
)

private class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val host = url.host
        val current = store.getOrPut(host) { mutableListOf() }
        synchronized(current) {
            for (cookie in cookies) {
                current.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                if (cookie.expiresAt > System.currentTimeMillis()) {
                    current.add(cookie)
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val host = url.host
        val result = mutableListOf<Cookie>()
        store.forEach { (domainKey, cookies) ->
            if (host == domainKey || host.endsWith(".$domainKey")) {
                synchronized(cookies) {
                    cookies.removeAll { it.expiresAt <= now }
                    result.addAll(cookies.filter { it.matches(url) })
                }
            }
        }
        return result
    }
}

class StockEnrichmentRepository(
    private val yahooApi: YahooFinanceApi = NetworkModule.yahooFinanceApi,
    private val yahooFallbackApi: YahooFinanceApi = NetworkModule.yahooFinanceFallbackApi,
    private val scannerApi: TradingViewScannerApi = NetworkModule.tradingViewScannerApi,
    private val appContext: Context? = null
) {
    private val deepCache = ConcurrentHashMap<String, StockDeepFinancialData>()
    private val newsCache = ConcurrentHashMap<String, Pair<Long, NewsSentimentSummary>>()
    private val announcementsCache = ConcurrentHashMap<String, Pair<Long, List<CorporateAnnouncement>>>()
    private val peerValuationCache = ConcurrentHashMap<String, Pair<Long, PeerValuationSnapshot>>()
    private val pdfPrefs = appContext?.applicationContext?.getSharedPreferences(PDF_PREFS_NAME, Context.MODE_PRIVATE)
    private val pdfDiskLock = Any()
    private val _shareholdingPdfBySymbol = MutableStateFlow<Map<String, ShareholdingPdfMetric>>(loadPersistedPdfCache())
    val shareholdingPdfBySymbol: StateFlow<Map<String, ShareholdingPdfMetric>> = _shareholdingPdfBySymbol.asStateFlow()
    private val pdfAttemptedAtByTicker = ConcurrentHashMap<String, Long>()
    private val pdfInFlightTickers: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val nseWarmMutex = Mutex()
    @Volatile
    private var lastNseWarmAtMillis: Long = 0L

    private val crumbMutex = Mutex()
    @Volatile
    private var cachedYahooCrumb: String? = null
    @Volatile
    private var cachedYahooCrumbAtMillis: Long = 0L

    private val cookieJar = InMemoryCookieJar()
    private val sessionClient: OkHttpClient by lazy {
        NetworkModule.newSharedClientBuilder()
            .cookieJar(cookieJar)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }
    private val multiSourceNewsRepo: NewsSentimentRepository by lazy {
        NewsSentimentRepository(
            primaryYahooApi = yahooApi,
            fallbackYahooApi = yahooFallbackApi,
            rssHttpClient = NetworkModule.rssHttpClient
        )
    }

    private fun loadPersistedPdfCache(): Map<String, ShareholdingPdfMetric> {
        val raw = pdfPrefs?.getString(PDF_CACHE_KEY, null)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val result = LinkedHashMap<String, ShareholdingPdfMetric>(root.length())
            val keys = root.keys()
            while (keys.hasNext()) {
                val ticker = keys.next()
                val obj = root.optJSONObject(ticker) ?: continue
                val latest = obj.optDouble("l", Double.NaN)
                val prev = obj.optDouble("p", Double.NaN)
                val qoq = obj.optDouble("q", Double.NaN)
                if (!latest.isFinite() || !prev.isFinite() || !qoq.isFinite()) continue
                result[ticker] = ShareholdingPdfMetric(
                    latestPdfPct = latest,
                    previousPdfPct = prev,
                    qoqChangePct = qoq,
                    promoterLatestPct = obj.optDouble("pr", Double.NaN).takeIf { it.isFinite() },
                    fiiLatestPct = obj.optDouble("fi", Double.NaN).takeIf { it.isFinite() },
                    diiLatestPct = obj.optDouble("di", Double.NaN).takeIf { it.isFinite() },
                    promoterPreviousPct = obj.optDouble("prp", Double.NaN).takeIf { it.isFinite() },
                    fiiPreviousPct = obj.optDouble("fip", Double.NaN).takeIf { it.isFinite() },
                    diiPreviousPct = obj.optDouble("dip", Double.NaN).takeIf { it.isFinite() },
                    promoterQoqPct = obj.optDouble("prq", Double.NaN).takeIf { it.isFinite() },
                    fiiQoqPct = obj.optDouble("fiq", Double.NaN).takeIf { it.isFinite() },
                    diiQoqPct = obj.optDouble("diq", Double.NaN).takeIf { it.isFinite() },
                    latestQuarterLabel = obj.optString("lq", "").takeIf { it.isNotBlank() },
                    previousQuarterLabel = obj.optString("pq", "").takeIf { it.isNotBlank() },
                    fetchedAtMillis = obj.optLong("t", 0L)
                )
            }
            result
        }.getOrElse { emptyMap() }
    }

    private fun persistPdfCacheSnapshot(map: Map<String, ShareholdingPdfMetric>) {
        val prefs = pdfPrefs ?: return
        synchronized(pdfDiskLock) {
            runCatching {
                val root = JSONObject()
                val entriesToSave = if (map.size > MAX_PERSISTED_PDF_ENTRIES) {
                    map.entries.sortedByDescending { it.value.fetchedAtMillis }.take(MAX_PERSISTED_PDF_ENTRIES)
                } else {
                    map.entries
                }
                for ((ticker, metric) in entriesToSave) {
                    val obj = JSONObject().apply {
                        put("l", metric.latestPdfPct)
                        put("p", metric.previousPdfPct)
                        put("q", metric.qoqChangePct)
                        metric.promoterLatestPct?.let { put("pr", it) }
                        metric.fiiLatestPct?.let { put("fi", it) }
                        metric.diiLatestPct?.let { put("di", it) }
                        metric.promoterPreviousPct?.let { put("prp", it) }
                        metric.fiiPreviousPct?.let { put("fip", it) }
                        metric.diiPreviousPct?.let { put("dip", it) }
                        metric.promoterQoqPct?.let { put("prq", it) }
                        metric.fiiQoqPct?.let { put("fiq", it) }
                        metric.diiQoqPct?.let { put("diq", it) }
                        metric.latestQuarterLabel?.let { put("lq", it) }
                        metric.previousQuarterLabel?.let { put("pq", it) }
                        put("t", metric.fetchedAtMillis)
                    }
                    root.put(ticker, obj)
                }
                prefs.edit().putString(PDF_CACHE_KEY, root.toString()).apply()
            }
        }
    }

    private fun publishShareholdingPdf(
        ticker: String,
        data: ShareholdingPatternData?,
        now: Long,
        sourceTag: String = "NSE"
    ): ShareholdingPdfMetric? {
        val key = tickerKey(ticker)
        if (key.isEmpty() || data == null) return null
        val freshMetric = computeShareholdingPdfMetric(data, fetchedAtMillis = now) ?: return null
        var effectiveMetric = freshMetric
        var updatedSnapshot: Map<String, ShareholdingPdfMetric>? = null
        _shareholdingPdfBySymbol.update { current ->
            val existing = current[key]
            // Never overwrite valid non-null shareholding data with null or placeholder zeros.
            val merged = if (existing != null) {
                fun keepValid(freshVal: Double?, oldVal: Double?): Double? = when {
                    freshVal != null && freshVal.isFinite() && freshVal > 0.0 -> freshVal
                    oldVal != null && oldVal.isFinite() && oldVal > 0.0 -> oldVal
                    else -> freshVal ?: oldVal
                }
                val promL = keepValid(freshMetric.promoterLatestPct, existing.promoterLatestPct)
                val promP = keepValid(freshMetric.promoterPreviousPct, existing.promoterPreviousPct)
                val fiiL = keepValid(freshMetric.fiiLatestPct, existing.fiiLatestPct)
                val fiiP = keepValid(freshMetric.fiiPreviousPct, existing.fiiPreviousPct)
                val diiL = keepValid(freshMetric.diiLatestPct, existing.diiLatestPct)
                val diiP = keepValid(freshMetric.diiPreviousPct, existing.diiPreviousPct)
                val promQoq = if (promL != null && promP != null) promL - promP else freshMetric.promoterQoqPct ?: existing.promoterQoqPct
                val fiiQoq = if (fiiL != null && fiiP != null) fiiL - fiiP else freshMetric.fiiQoqPct ?: existing.fiiQoqPct
                val diiQoq = if (diiL != null && diiP != null) diiL - diiP else freshMetric.diiQoqPct ?: existing.diiQoqPct
                val latestParts = listOfNotNull(promL, fiiL, diiL)
                val prevParts = listOfNotNull(promP, fiiP, diiP)
                val qoqParts = listOfNotNull(promQoq, fiiQoq, diiQoq).filter { it.isFinite() }
                val latestPdf = if (latestParts.isNotEmpty()) latestParts.sum() else freshMetric.latestPdfPct
                val prevPdf = if (prevParts.isNotEmpty()) prevParts.sum() else freshMetric.previousPdfPct
                val qoqPdf = if (qoqParts.isNotEmpty()) qoqParts.sum() else (latestPdf - prevPdf)
                existing.copy(
                    latestPdfPct = latestPdf,
                    previousPdfPct = prevPdf,
                    qoqChangePct = qoqPdf,
                    promoterLatestPct = promL,
                    promoterPreviousPct = promP,
                    fiiLatestPct = fiiL,
                    fiiPreviousPct = fiiP,
                    diiLatestPct = diiL,
                    diiPreviousPct = diiP,
                    promoterQoqPct = promQoq,
                    fiiQoqPct = fiiQoq,
                    diiQoqPct = diiQoq,
                    latestQuarterLabel = freshMetric.latestQuarterLabel ?: existing.latestQuarterLabel,
                    previousQuarterLabel = freshMetric.previousQuarterLabel ?: existing.previousQuarterLabel,
                    fetchedAtMillis = now
                )
            } else {
                freshMetric
            }
            effectiveMetric = merged
            val next = HashMap<String, ShareholdingPdfMetric>(current.size + 2)
            next.putAll(current)
            next[key] = merged
            updatedSnapshot = next
            next
        }
        updatedSnapshot?.let { persistPdfCacheSnapshot(it) }
        // Immediately recalculate SS and TOT in UnifiedScoreEngine across all tabs.
        val summary = com.example.domain.indicator.ShareholdingScoreCalculator.evaluate(effectiveMetric)
        if (summary.hasData) {
            com.example.domain.indicator.UnifiedScoreEngine.publishShareholdingUpdates(
                mapOf(key to summary)
            )
        }
        if (ssDebugLoggedCount.getAndIncrement() < 5) {
            Log.d(
                SS_DEBUG_TAG,
                "symbol=$key promoterQoq=${effectiveMetric.promoterQoqPct} fiiQoq=${effectiveMetric.fiiQoqPct} " +
                    "diiQoq=${effectiveMetric.diiQoqPct} fPctQoq=${summary.pdfQoqPct} " +
                    "ssScore=${summary.takeIf { it.hasData }?.score} source=$sourceTag"
            )
        }
        // Persist quarterly shareholding to Room QualityFundamentalStock cache (7-day TTL) off main thread.
        persistShareholdingToQualityRoom(key, effectiveMetric, summary, now)
        return effectiveMetric
    }

    private fun persistShareholdingToQualityRoom(
        ticker: String,
        metric: ShareholdingPdfMetric,
        summary: com.example.domain.model.ShareholdingScoreSummary,
        nowMillis: Long
    ) {
        val ctx = appContext ?: return
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val dao = com.example.data.local.MarketDatabase.getInstance(ctx).qualityFundamentalStockDao()
                val candidates = listOf("$ticker.NS", "$ticker.BO", ticker)
                val rows = dao.getBySymbols(candidates)
                if (rows.isEmpty()) return@runCatching
                val updatedRows = rows.map { row ->
                    fun keep(newV: Double?, oldV: Double?): Double? = when {
                        newV != null && newV.isFinite() && newV > 0.0 -> newV
                        oldV != null && oldV.isFinite() && oldV > 0.0 -> oldV
                        else -> newV ?: oldV
                    }
                    row.copy(
                        promoterHolding = keep(metric.promoterLatestPct, row.promoterHolding),
                        fiiHolding = keep(metric.fiiLatestPct, row.fiiHolding),
                        diiHolding = keep(metric.diiLatestPct, row.diiHolding),
                        promoterQoqPct = metric.promoterQoqPct?.takeIf { it.isFinite() } ?: row.promoterQoqPct,
                        fiiQoqPct = metric.fiiQoqPct?.takeIf { it.isFinite() } ?: row.fiiQoqPct,
                        diiQoqPct = metric.diiQoqPct?.takeIf { it.isFinite() } ?: row.diiQoqPct,
                        pdfLatestPct = metric.latestPdfPct.takeIf { it.isFinite() && it > 0.0 } ?: row.pdfLatestPct,
                        pdfQoqPct = metric.qoqChangePct.takeIf { it.isFinite() } ?: row.pdfQoqPct,
                        ssScore = if (summary.hasData) summary.score else row.ssScore,
                        shareholdingBackfilledAtMillis = nowMillis
                    )
                }
                dao.upsertAll(updatedRows)
            }
        }
    }

    suspend fun fetchShareholdingPdf(
        symbol: String,
        forceRefresh: Boolean = false
    ): ShareholdingPdfMetric? = withContext(Dispatchers.IO) {
        val key = tickerKey(symbol)
        if (key.isEmpty()) return@withContext null
        val now = System.currentTimeMillis()
        val cached = _shareholdingPdfBySymbol.value[key]
        val hasAnySplitQoq = cached != null &&
            (cached.promoterQoqPct != null || cached.fiiQoqPct != null || cached.diiQoqPct != null)
        val shareholdingTtl = DataFreshnessPolicy.ttlMillisFor(DataTier.TIER_5_SHAREHOLDING, now)
        if (!forceRefresh && cached != null && hasAnySplitQoq &&
            (now - cached.fetchedAtMillis) < shareholdingTtl &&
            !DataFreshnessPolicy.shouldFetch(key, DataTier.TIER_5_SHAREHOLDING, now, lastFetchedOverride = cached.fetchedAtMillis)
        ) {
            if (ssDebugLoggedCount.getAndIncrement() < 5) {
                val cachedSummary = com.example.domain.indicator.ShareholdingScoreCalculator.evaluate(cached)
                Log.d(
                    SS_DEBUG_TAG,
                    "symbol=$key promoterQoq=${cached.promoterQoqPct} fiiQoq=${cached.fiiQoqPct} " +
                        "diiQoq=${cached.diiQoqPct} fPctQoq=${cachedSummary.pdfQoqPct} " +
                        "ssScore=${cachedSummary.takeIf { it.hasData }?.score} source=CACHE"
                )
            }
            return@withContext cached
        }
        val lastAttempt = pdfAttemptedAtByTicker[key]
        if (!forceRefresh && cached == null && lastAttempt != null && (now - lastAttempt) < PDF_NEGATIVE_CACHE_TTL_MS) {
            return@withContext null
        }
        if (!pdfInFlightTickers.add(key)) {
            return@withContext cached
        }
        try {
            pdfAttemptedAtByTicker[key] = now
            val data = withTimeoutOrNull(10_500L) { fetchNseShareholding(key) }
            val resolvedSource = when {
                data?.sourceLabel?.contains("Screener.in", ignoreCase = true) == true -> "Screener.in"
                data != null -> "NSE"
                else -> "NONE"
            }
            val published = publishShareholdingPdf(key, data, System.currentTimeMillis(), sourceTag = resolvedSource)
            if (published != null) {
                DataFreshnessPolicy.markFetched(key, DataTier.TIER_5_SHAREHOLDING, published.fetchedAtMillis)
            }
            published ?: cached
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.d(TAG, "Shareholding PDF fetch failed for $key: ${t.message}")
            cached
        } finally {
            pdfInFlightTickers.remove(key)
        }
    }

    suspend fun hydrateShareholdingPdfBatch(
        symbols: List<String>,
        maxConcurrency: Int = 5,
        maxBatchSize: Int = MAX_PDF_BATCH_SIZE
    ) = withContext(Dispatchers.IO) {
        if (symbols.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        val currentMap = _shareholdingPdfBySymbol.value
        val shareholdingTtl = DataFreshnessPolicy.ttlMillisFor(DataTier.TIER_5_SHAREHOLDING, now)
        val toFetch = symbols.asSequence()
            .map { tickerKey(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .filter { key ->
                val cached = currentMap[key]
                val freshCached = cached != null &&
                    (now - cached.fetchedAtMillis) < shareholdingTtl &&
                    !DataFreshnessPolicy.shouldFetch(key, DataTier.TIER_5_SHAREHOLDING, now, lastFetchedOverride = cached.fetchedAtMillis)
                val recentMiss = cached == null &&
                    (pdfAttemptedAtByTicker[key]?.let { (now - it) < PDF_NEGATIVE_CACHE_TTL_MS } == true)
                !freshCached && !recentMiss && key !in pdfInFlightTickers
            }
            .take(maxBatchSize.coerceIn(1, MAX_PDF_BATCH_SIZE))
            .toList()
        if (toFetch.isEmpty()) return@withContext

        ensureNseSessionWarmed()
        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 5))
        coroutineScope {
            toFetch.map { key ->
                async {
                    semaphore.withPermit {
                        fetchShareholdingPdf(key, forceRefresh = false)
                    }
                }
            }.awaitAll()
        }
    }

    fun getCachedDeepFinancialData(symbol: String): StockDeepFinancialData? =
        deepCache[symbol] ?: deepCache[symbol.uppercase(Locale.US)]

    fun getAllCachedDeepFinancialData(): Map<String, StockDeepFinancialData> =
        deepCache.toMap()

    suspend fun fetchDeepFinancialData(
        symbol: String,
        baseStock: IntradayStock? = null,
        forceRefresh: Boolean = false
    ): StockDeepFinancialData = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cached = deepCache[symbol]
        if (!forceRefresh && cached != null &&
            !DataFreshnessPolicy.shouldFetch(
                symbol = symbol,
                tier = DataTier.TIER_4_QUARTERLY,
                nowMillis = now,
                lastFetchedOverride = cached.fetchedAtMillis
            )
        ) {
            MultiTimeframeTechnicalCalculator.putCachedBeta(symbol, cached.metrics.beta)
            return@withContext cached
        }

        val ticker = symbol.substringBefore('.').trim().uppercase(Locale.US)
        val tvDeferred = async {
            withTimeoutOrNull(6_000L) { fetchTradingViewDetailRow(symbol) }
        }
        val tsDeferred = async {
            withTimeoutOrNull(8_000L) { fetchYahooTimeseries(symbol) }
        }
        val qSummaryDeferred = async {
            withTimeoutOrNull(7_000L) { fetchYahooQuoteSummaryStats(symbol) }
        }
        val nseShareholdingDeferred = async {
            withTimeoutOrNull(10_500L) { fetchNseShareholding(ticker) }
        }

        val tv = tvDeferred.await()
        val ts = tsDeferred.await()
        val qStats = qSummaryDeferred.await()
        val nseShareholding = nseShareholdingDeferred.await()

        val baseMap = ts?.seriesByType.orEmpty()
        val supplemental = qStats?.supplementalSeries.orEmpty()
        val map = if (supplemental.isEmpty()) {
            baseMap
        } else {
            val merged = LinkedHashMap<String, List<FinancialPeriodPoint>>(baseMap.size + supplemental.size)
            merged.putAll(baseMap)
            for ((key, extraPoints) in supplemental) {
                val existing = merged[key].orEmpty()
                if (existing.isEmpty()) {
                    merged[key] = extraPoints
                } else {
                    val existingEpochs = existing.mapTo(HashSet()) { it.epochSeconds / 86_400L }
                    val missing = extraPoints.filter { (it.epochSeconds / 86_400L) !in existingEpochs }
                    if (missing.isNotEmpty()) {
                        merged[key] = (existing + missing).sortedByDescending { it.epochSeconds }
                    }
                }
            }
            merged
        }
        val fm = baseStock?.fundamentalSummary?.metrics

        val revAnnual = map["annualTotalRevenue"].orEmpty()
        val revQuarterly = map["quarterlyTotalRevenue"].orEmpty()
        val revenueRow = FinancialAnalysisCalculator.buildPnlGrowthRow(
            metricName = "Revenue",
            annualSeries = revAnnual,
            quarterlySeries = revQuarterly,
            fallbackQoqPct = tv?.revQoqPct ?: fm?.salesQoqGrowthPct,
            fallbackQoyPct = tv?.revQoyPct ?: fm?.salesQoqYoyGrowthPct,
            fallbackTtmYoyPct = tv?.revTtmPct ?: fm?.salesTtmGrowthPct,
            fallbackYoyPct = tv?.revYoyFyPct ?: fm?.salesYoyGrowthPct
        )

        val opProfitAnnual = map["annualOperatingIncome"].orEmpty().ifEmpty { map["annualEBIT"].orEmpty() }
        val opProfitQuarterly = map["quarterlyOperatingIncome"].orEmpty().ifEmpty { map["quarterlyEBIT"].orEmpty() }
        val operatingProfitRow = FinancialAnalysisCalculator.buildPnlGrowthRow(
            metricName = "Operating Profit",
            annualSeries = opProfitAnnual,
            quarterlySeries = opProfitQuarterly,
            fallbackQoqPct = tv?.ebitdaQoqPct ?: fm?.ebitdaQoqGrowthPct,
            fallbackQoyPct = tv?.ebitdaQoyPct ?: fm?.ebitdaQoqYoyGrowthPct,
            fallbackTtmYoyPct = tv?.ebitdaTtmPct ?: fm?.ebitdaTtmGrowthPct,
            fallbackYoyPct = tv?.ebitdaYoyFyPct ?: fm?.ebitdaYoyGrowthPct
        )

        val patAnnual = map["annualNetIncome"].orEmpty()
        val patQuarterly = map["quarterlyNetIncome"].orEmpty()
        val patRow = FinancialAnalysisCalculator.buildPnlGrowthRow(
            metricName = "PAT",
            annualSeries = patAnnual,
            quarterlySeries = patQuarterly,
            fallbackQoqPct = tv?.patQoqPct ?: fm?.profitQoqGrowthPct,
            fallbackQoyPct = tv?.patQoyPct ?: fm?.profitQoqYoyGrowthPct,
            fallbackTtmYoyPct = tv?.patTtmPct ?: fm?.profitTtmGrowthPct,
            fallbackYoyPct = tv?.patYoyFyPct ?: fm?.profitYoyGrowthPct
        )

        val epsAnnual = map["annualDilutedEPS"].orEmpty()
        val epsQuarterly = map["quarterlyDilutedEPS"].orEmpty()
        val epsRow = FinancialAnalysisCalculator.buildPnlGrowthRow(
            metricName = "Diluted EPS",
            annualSeries = epsAnnual,
            quarterlySeries = epsQuarterly,
            fallbackQoqPct = tv?.epsQoqPct ?: fm?.epsQoqGrowthPct,
            fallbackQoyPct = tv?.epsQoyPct ?: fm?.epsQoqYoyGrowthPct,
            fallbackTtmYoyPct = tv?.epsTtmPct ?: fm?.epsTtmGrowthPct,
            fallbackYoyPct = tv?.epsYoyFyPct ?: fm?.epsYoyGrowthPct
        )

        val quarterlyRevSeries = map["quarterlyTotalRevenue"].orEmpty()
        val annualRevSeries = map["annualTotalRevenue"].orEmpty()
        val quarterlyPatSeries = map["quarterlyNetIncome"].orEmpty()
        val annualPatSeries = map["annualNetIncome"].orEmpty()

        val quarterlyTtmRevenue = sumLatestFour(quarterlyRevSeries)
        val annualLatestRevenue = annualRevSeries.maxByOrNull { it.epochSeconds }?.value
        val latestQuarterRevPoint = quarterlyRevSeries.maxByOrNull { it.epochSeconds }
        val ttmRevenue = quarterlyTtmRevenue ?: annualLatestRevenue ?: latestQuarterRevPoint?.value

        val quarterlyTtmOpIncome = sumLatestFour(opProfitQuarterly)
        val annualLatestOpIncome = opProfitAnnual.maxByOrNull { it.epochSeconds }?.value
        val latestQuarterOpPoint = opProfitQuarterly.maxByOrNull { it.epochSeconds }
        val ttmOpIncome = quarterlyTtmOpIncome ?: annualLatestOpIncome ?: latestQuarterOpPoint?.value
        val computedOpm = when {
            quarterlyTtmRevenue != null && quarterlyTtmRevenue > 0.0 && quarterlyTtmOpIncome != null ->
                (quarterlyTtmOpIncome / quarterlyTtmRevenue) * 100.0
            annualLatestRevenue != null && annualLatestRevenue > 0.0 && annualLatestOpIncome != null ->
                (annualLatestOpIncome / annualLatestRevenue) * 100.0
            latestQuarterRevPoint != null && latestQuarterRevPoint.value > 0.0 &&
                latestQuarterOpPoint != null && abs(latestQuarterRevPoint.epochSeconds - latestQuarterOpPoint.epochSeconds) <= 15L * 86_400L ->
                (latestQuarterOpPoint.value / latestQuarterRevPoint.value) * 100.0
            else -> null
        }

        val quarterlyTtmNetIncome = sumLatestFour(quarterlyPatSeries)
        val annualLatestNetIncome = annualPatSeries.maxByOrNull { it.epochSeconds }?.value
        val latestQuarterPatPoint = quarterlyPatSeries.maxByOrNull { it.epochSeconds }
        val computedNpm = when {
            quarterlyTtmRevenue != null && quarterlyTtmRevenue > 0.0 && quarterlyTtmNetIncome != null ->
                (quarterlyTtmNetIncome / quarterlyTtmRevenue) * 100.0
            annualLatestRevenue != null && annualLatestRevenue > 0.0 && annualLatestNetIncome != null ->
                (annualLatestNetIncome / annualLatestRevenue) * 100.0
            latestQuarterRevPoint != null && latestQuarterRevPoint.value > 0.0 &&
                latestQuarterPatPoint != null && abs(latestQuarterRevPoint.epochSeconds - latestQuarterPatPoint.epochSeconds) <= 15L * 86_400L ->
                (latestQuarterPatPoint.value / latestQuarterRevPoint.value) * 100.0
            else -> null
        }

        val depAmortQuarterly = map["quarterlyReconciledDepreciation"]
            ?.takeIf { it.isNotEmpty() }
            ?: map["quarterlyDepreciationAndAmortization"]?.takeIf { it.isNotEmpty() }
            ?: map["quarterlyDepreciationAndAmortizationInIncomeStatement"].orEmpty()
        val depAmortAnnual = map["annualReconciledDepreciation"]
            ?.takeIf { it.isNotEmpty() }
            ?: map["annualDepreciationAndAmortization"]?.takeIf { it.isNotEmpty() }
            ?: map["annualDepreciationAndAmortizationInIncomeStatement"].orEmpty()
        val quarterlyTtmDepAmort = sumLatestFour(depAmortQuarterly)
        val annualLatestDepAmort = depAmortAnnual.maxByOrNull { it.epochSeconds }?.value
        val latestQuarterDepPoint = depAmortQuarterly.maxByOrNull { it.epochSeconds }
        val ttmDepAmort = quarterlyTtmDepAmort ?: annualLatestDepAmort ?: latestQuarterDepPoint?.value

        val quarterlyDirectEbitda = sumLatestFour(map["quarterlyEBITDA"].orEmpty())
        val annualDirectEbitda = map["annualEBITDA"]?.maxByOrNull { it.epochSeconds }?.value
        val latestQuarterEbitda = map["quarterlyEBITDA"]?.maxByOrNull { it.epochSeconds }?.value
        val computedTtmEbitda = FinancialAnalysisCalculator.computeEbitda(
            directEbitda = quarterlyDirectEbitda,
            operatingProfit = quarterlyTtmOpIncome,
            depreciationAndAmortization = quarterlyTtmDepAmort
        )
        val computedAnnualEbitda = FinancialAnalysisCalculator.computeEbitda(
            directEbitda = annualDirectEbitda,
            operatingProfit = annualLatestOpIncome,
            depreciationAndAmortization = annualLatestDepAmort
        )
        val computedFallbackEbitda = FinancialAnalysisCalculator.computeEbitda(
            directEbitda = quarterlyDirectEbitda ?: annualDirectEbitda ?: latestQuarterEbitda,
            operatingProfit = ttmOpIncome,
            depreciationAndAmortization = ttmDepAmort
        )
        val computedEbitdaCr = (computedTtmEbitda ?: computedAnnualEbitda ?: computedFallbackEbitda)
            ?.let { it / 10_000_000.0 }
        val computedTtmEbitdaMarginPct = FinancialAnalysisCalculator.computeEbitdaMarginPct(
            ebitda = computedTtmEbitda,
            revenue = quarterlyTtmRevenue
        )
        val computedAnnualEbitdaMarginPct = FinancialAnalysisCalculator.computeEbitdaMarginPct(
            ebitda = computedAnnualEbitda,
            revenue = annualLatestRevenue
        )
        val computedFallbackEbitdaMarginPct = FinancialAnalysisCalculator.computeEbitdaMarginPct(
            ebitda = computedFallbackEbitda,
            revenue = ttmRevenue
        )
        val computedOpmTrendDeltaPct = computeSeriesMarginTrendDeltaPct(
            quarterlyNumerator = opProfitQuarterly,
            quarterlyRevenue = quarterlyRevSeries,
            annualNumerator = opProfitAnnual,
            annualRevenue = annualRevSeries
        ) ?: computeSeriesMarginTrendDeltaPct(
            quarterlyNumerator = quarterlyPatSeries,
            quarterlyRevenue = quarterlyRevSeries,
            annualNumerator = annualPatSeries,
            annualRevenue = annualRevSeries
        )

        val computedEpsTtm = sumLatestFour(map["quarterlyDilutedEPS"].orEmpty())
            ?: map["annualDilutedEPS"]?.maxByOrNull { it.epochSeconds }?.value

        val latestAssets = latestValue(map["quarterlyTotalAssets"].orEmpty())
            ?: latestValue(map["annualTotalAssets"].orEmpty())
        val latestCurrLiab = latestValue(map["quarterlyCurrentLiabilities"].orEmpty())
            ?: latestValue(map["annualCurrentLiabilities"].orEmpty())
        val computedRoce = if (ttmOpIncome != null && latestAssets != null && latestCurrLiab != null) {
            val capEmployed = latestAssets - latestCurrLiab
            if (capEmployed > 0.0) (ttmOpIncome / capEmployed) * 100.0 else null
        } else null

        val latestDebt = latestValue(map["quarterlyTotalDebt"].orEmpty())
            ?: latestValue(map["annualTotalDebt"].orEmpty())
        val latestEquity = latestValue(map["quarterlyStockholdersEquity"].orEmpty())
            ?: latestValue(map["annualStockholdersEquity"].orEmpty())
        val computedDe = if (latestDebt != null && latestEquity != null && latestEquity > 0.0) {
            latestDebt / latestEquity
        } else null

        val effectiveRoce = computedRoce ?: tv?.roicPct ?: fm?.roicPct
        val effectiveOpm = tv?.opmPct ?: qStats?.opmPct ?: computedOpm ?: fm?.operatingMarginPct
        val effectiveEbitdaCr = tv?.ebitdaCr ?: qStats?.ebitdaCr ?: computedEbitdaCr
        val effectiveRevenueCr = tv?.totalRevenueCr
            ?: qStats?.totalRevenueCr
            ?: ttmRevenue?.let { it / 10_000_000.0 }
        val effectiveEbitdaMarginPct = FinancialAnalysisCalculator.computeEbitdaMarginPct(
            ebitda = effectiveEbitdaCr,
            revenue = effectiveRevenueCr,
            directEbitdaMarginPct = tv?.ebitdaMarginPct
                ?: qStats?.ebitdaMarginPct
                ?: computedTtmEbitdaMarginPct
                ?: computedAnnualEbitdaMarginPct
                ?: computedFallbackEbitdaMarginPct
                ?: fm?.ebitdaMarginPct
        )
        val effectivePe = tv?.peRatio ?: qStats?.peRatio ?: fm?.peRatio?.takeIf { it > 0.0 && fm.peRatio != 22.0 }
        val effectivePb = tv?.pbRatio ?: qStats?.pbRatio
        val effectiveRoe = tv?.roePct ?: qStats?.roePct ?: fm?.roePct?.takeIf { fm.roePct != 14.0 }
        val effectiveDe = tv?.debtToEquity ?: qStats?.debtToEquity ?: computedDe ?: fm?.debtToEquity
        val effectiveEps = tv?.epsDilutedTtm ?: qStats?.epsTtm ?: computedEpsTtm
        val effectiveMarketCapCr = tv?.marketCapCr ?: baseStock?.metadata?.marketCapCr?.takeIf { it > 0L }
        val effectiveNpm = tv?.npmPct ?: qStats?.npmPct ?: computedNpm ?: fm?.netMarginPct
        val effectiveEvEbitda = tv?.evToEbitda ?: qStats?.evToEbitda
        val effectiveCurrentRatio = tv?.currentRatio ?: qStats?.currentRatio
        val effectiveDivYield = tv?.divYieldPct ?: qStats?.dividendYieldPct
        val effectiveBeta = tv?.beta
            ?: qStats?.beta
            ?: MultiTimeframeTechnicalCalculator.getCachedBeta(symbol)
        if (effectiveBeta != null && effectiveBeta.isFinite()) {
            MultiTimeframeTechnicalCalculator.putCachedBeta(symbol, effectiveBeta)
        }

        val metrics = OtherFinancialMetrics(
            opmPct = effectiveOpm,
            ebitdaCr = effectiveEbitdaCr,
            ebitdaMarginPct = effectiveEbitdaMarginPct,
            peRatio = effectivePe,
            pbRatio = effectivePb,
            roePct = effectiveRoe,
            rocePct = effectiveRoce,
            debtToEquity = effectiveDe,
            epsTtm = effectiveEps,
            marketCapCr = effectiveMarketCapCr,
            npmPct = effectiveNpm,
            evToEbitda = effectiveEvEbitda,
            currentRatio = effectiveCurrentRatio,
            dividendYieldPct = effectiveDivYield,
            opmTrendDeltaPct = computedOpmTrendDeltaPct,
            beta = effectiveBeta
        )

        val shareholding = resolveShareholding(nseShareholding, qStats)
        publishShareholdingPdf(ticker, nseShareholding, now)
        if (qStats != null) {
            AnalystRatingHub.fromYahooQuoteSummary(
                symbol = symbol,
                recommendationKey = qStats.recommendationKey,
                recommendationMean = qStats.recommendationMean,
                numberOfAnalystOpinions = qStats.numberOfAnalystOpinions,
                strongBuy = qStats.recStrongBuy,
                buy = qStats.recBuy,
                hold = qStats.recHold,
                sell = qStats.recSell,
                strongSell = qStats.recStrongSell,
                fetchedAtMillis = now,
                targetMeanPrice = qStats.targetMeanPrice
            )?.let { snap ->
                AnalystRatingHub.upsertAll(listOf(snap), forcePersist = true)
            }
        }
        val sources = buildList {
            if (tv != null) add("TradingView India")
            if (ts != null && map.isNotEmpty()) add("Yahoo Fundamentals")
            if (nseShareholding != null) add("NSE Shareholding")
            else if (qStats?.insidersHeldPct != null || qStats?.institutionsHeldPct != null) add("Yahoo Holders")
        }.joinToString(" • ").ifBlank { "Live Quote Only" }

        val data = StockDeepFinancialData(
            pnlGrowthRows = listOf(revenueRow, operatingProfitRow, patRow, epsRow),
            metrics = metrics,
            shareholding = shareholding,
            sourceNote = sources,
            fetchedAtMillis = now
        )
        deepCache[symbol] = data
        DataFreshnessPolicy.markFetched(symbol, DataTier.TIER_4_QUARTERLY, now)
        if (nseShareholding != null) {
            DataFreshnessPolicy.markFetched(ticker, DataTier.TIER_5_SHAREHOLDING, now)
        }
        data
    }

    suspend fun fetchCompanyNews(
        symbol: String,
        companyName: String?,
        forceRefresh: Boolean = false
    ): NewsSentimentSummary = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cached = newsCache[symbol]
        if (!forceRefresh && cached != null) {
            val fresh = if (cached.second.articles.isNotEmpty()) {
                !DataFreshnessPolicy.shouldFetch(symbol, DataTier.TIER_5_NEWS, now, lastFetchedOverride = cached.first)
            } else {
                (now - cached.first) < EMPTY_NEWS_CACHE_TTL_MS
            }
            if (fresh) {
                return@withContext cached.second
            }
        }

        val ticker = symbol.substringBefore('.').trim().uppercase(Locale.US)
        val effectiveCompany = companyName?.trim().orEmpty()
        val cleanCompany = effectiveCompany
            .replace(Regex("\\b(Limited|Ltd\\.?|Industries|India|Private|Pvt\\.?)\\b", RegexOption.IGNORE_CASE), "")
            .trim()
            .takeIf { it.length >= 3 }

        val (directNseFilings, multiSourceState, yahooFallbackArticles) = coroutineScope {
            val nseDeferred = async {
                runCatching {
                    fetchCorporateAnnouncements(symbol = symbol, forceRefresh = forceRefresh)
                }.getOrDefault(emptyList())
            }
            val multiSourceDeferred = async {
                withTimeoutOrNull(6_500L) {
                    runCatching {
                        multiSourceNewsRepo.fetchStockNewsSentiment(
                            symbol = symbol,
                            companyName = effectiveCompany,
                            forceRefresh = forceRefresh
                        )
                    }.getOrNull()
                }
            }
            val yahooDeferred = async {
                withTimeoutOrNull(4_500L) {
                    fetchYahooStockNewsFallback(
                        symbol = symbol,
                        ticker = ticker,
                        cleanCompany = cleanCompany
                    )
                }.orEmpty()
            }
            Triple(nseDeferred.await(), multiSourceDeferred.await(), yahooDeferred.await())
        }

        val filingArticles = mutableListOf<StockNewsArticle>()
        if (directNseFilings.isNotEmpty()) {
            directNseFilings.forEachIndexed { idx, ann ->
                val (sentiment, score) = NewsSentimentAnalyzer.scoreHeadline("${ann.category} ${ann.title}")
                val categoryLabel = ann.category.trim().ifBlank { inferFilingCategory(ann.title) }
                val cleanLink = normalizeExternalUrl(ann.attachmentUrl)
                    .ifBlank { "https://www.nseindia.com/get-quotes/equity?symbol=${URLEncoder.encode(ticker, "UTF-8")}" }
                filingArticles.add(
                    StockNewsArticle(
                        id = "nse_${ticker}_${idx}_${ann.title.hashCode()}",
                        title = ann.title.trim(),
                        publisher = categoryLabel,
                        link = cleanLink,
                        publishedAtSec = ann.publishedAtSec,
                        sentiment = sentiment,
                        sentimentScore = score,
                        sourceType = NewsFeedSourceType.NSE_FILING,
                        category = categoryLabel,
                        displayDateText = ann.dateText
                    )
                )
            }
        } else {
            // Fallback: query Google News RSS specifically for NSE corporate announcements/filings
            val rssFilings = withTimeoutOrNull(4_500L) {
                fetchGoogleNewsRssAnnouncements(ticker = ticker, companyName = effectiveCompany)
            }.orEmpty()
            filingArticles.addAll(rssFilings)
        }

        val newsArticles = mutableListOf<StockNewsArticle>()
        if (multiSourceState is NewsSentimentUiState.Success) {
            multiSourceState.summary.headlines.forEach { h ->
                val (sentiment, score) = NewsSentimentAnalyzer.scoreHeadline(h.title)
                val looksLikeFiling = isOfficialFilingHeadline(h.title, h.publisher, h.link)
                val sourceType = if (looksLikeFiling) NewsFeedSourceType.NSE_FILING else NewsFeedSourceType.NEWS
                val category = if (looksLikeFiling) inferFilingCategory(h.title) else ""
                newsArticles.add(
                    StockNewsArticle(
                        id = h.id,
                        title = h.title.trim(),
                        publisher = h.publisher.trim().ifBlank { "Financial News" },
                        link = normalizeExternalUrl(h.link),
                        publishedAtSec = h.publishedAtMillis / 1000L,
                        sentiment = sentiment,
                        sentimentScore = score,
                        sourceType = sourceType,
                        category = category
                    )
                )
            }
        }

        if (newsArticles.size < 4 && yahooFallbackArticles.isNotEmpty()) {
            newsArticles.addAll(yahooFallbackArticles)
        }

        // Deduplicate by normalized title/link while prioritizing official NSE filings first on collisions
        val deduped = LinkedHashMap<String, StockNewsArticle>()
        fun addIfUnique(item: StockNewsArticle) {
            val normTitle = item.title
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()
                .take(72)
            if (normTitle.length < 8) return
            if (normTitle !in deduped) {
                deduped[normTitle] = item
            }
        }
        filingArticles.forEach(::addIfUnique)
        newsArticles.forEach(::addIfUnique)

        val hardCutoffSec = (now / 1000L) - (14L * 86_400L)
        fun isFreshAndClean(item: StockNewsArticle): Boolean {
            if (NewsSentimentAnalyzer.isNoiseHeadline(item.title)) return false
            return item.publishedAtSec <= 0L || item.publishedAtSec >= hardCutoffSec
        }

        // Keep top fresh filings and top fresh verified news blended cleanly by recency & catalyst priority
        val topFilings = deduped.values
            .filter { it.sourceType == NewsFeedSourceType.NSE_FILING && isFreshAndClean(it) }
            .sortedWith(
                compareByDescending<StockNewsArticle> { it.publishedAtSec }
                    .thenBy { NewsSentimentAnalyzer.catalystPriority(it.category, it.title) }
            )
            .take(8)
        val topNews = deduped.values
            .filter { it.sourceType == NewsFeedSourceType.NEWS && isFreshAndClean(it) }
            .sortedByDescending { it.publishedAtSec }
            .take(8)

        val merged = (topFilings + topNews)
            .sortedWith(
                compareByDescending<StockNewsArticle> { it.publishedAtSec > 0L }
                    .thenByDescending { it.publishedAtSec }
                    .thenBy { NewsSentimentAnalyzer.catalystPriority(it.category, it.title) }
                    .thenBy { if (it.sourceType == NewsFeedSourceType.NSE_FILING) 0 else 1 }
            )
            .take(14)

        val summary = NewsSentimentAnalyzer.summarize(
            articles = merged,
            ticker = ticker,
            companyName = effectiveCompany,
            nowMillis = now
        )
        newsCache[symbol] = now to summary
        if (merged.isNotEmpty()) {
            DataFreshnessPolicy.markFetched(symbol, DataTier.TIER_5_NEWS, now)
        }
        summary
    }

    private suspend fun fetchYahooStockNewsFallback(
        symbol: String,
        ticker: String,
        cleanCompany: String?
    ): List<StockNewsArticle> {
        val queries = listOfNotNull(
            symbol,
            cleanCompany?.let { "$it NSE" }
        ).distinct()

        val collected = LinkedHashMap<String, YahooNewsItem>()
        for (q in queries) {
            val items = runCatching {
                yahooApi.searchSymbols(query = q, quotesCount = 1, newsCount = 12).news.orEmpty()
            }.recoverCatching {
                yahooFallbackApi.searchSymbols(query = q, quotesCount = 1, newsCount = 12).news.orEmpty()
            }.getOrNull().orEmpty()

            for (item in items) {
                val title = item.title?.trim()?.takeIf { it.isNotBlank() } ?: continue
                val key = item.uuid ?: title.lowercase(Locale.US)
                if (key !in collected) {
                    collected[key] = item
                }
            }
            if (collected.size >= 8) break
        }

        val companyTokens = extractCompanyMatchTokens(cleanCompany)
        return collected.values
            .filter { item ->
                val title = item.title.orEmpty()
                val matchesTicker = item.relatedTickers.orEmpty().any {
                    it.equals(symbol, ignoreCase = true) || it.startsWith("$ticker.", ignoreCase = true)
                }
                matchesTicker || isTextRelevantToStock(title, ticker, companyTokens)
            }
            .sortedByDescending { it.providerPublishTime ?: 0L }
            .take(8)
            .mapIndexed { idx, item ->
                val title = item.title.orEmpty().trim()
                val (sentiment, score) = NewsSentimentAnalyzer.scoreHeadline(title)
                StockNewsArticle(
                    id = item.uuid ?: "yahoo_${ticker}_${idx}_${title.hashCode()}",
                    title = title,
                    publisher = item.publisher?.trim().orEmpty().ifBlank { "Yahoo Finance" },
                    link = normalizeExternalUrl(item.link.orEmpty()),
                    publishedAtSec = item.providerPublishTime ?: 0L,
                    sentiment = sentiment,
                    sentimentScore = score,
                    sourceType = NewsFeedSourceType.NEWS
                )
            }
    }

    private fun fetchGoogleNewsRssAnnouncements(
        ticker: String,
        companyName: String
    ): List<StockNewsArticle> {
        if (ticker.isBlank()) return emptyList()
        val shortCompany = companyName
            .replace(Regex("\\b(Limited|Ltd\\.?|Private|Pvt\\.?)\\b", RegexOption.IGNORE_CASE), "")
            .trim()
        val companyTokens = extractCompanyMatchTokens(shortCompany)

        val queryList = buildList {
            if (shortCompany.length >= 3) {
                add("(\"$ticker\" OR \"$shortCompany\") (site:nseindia.com OR \"NSE\" OR \"board meeting\" OR \"quarterly results\" OR dividend OR allotment OR \"order\" OR filing) when:7d")
                add("\"$shortCompany\" (results OR dividend OR \"board meeting\" OR NSE OR BSE) when:14d")
            } else {
                add("\"$ticker\" (site:nseindia.com OR \"NSE announcement\" OR \"board meeting\" OR \"quarterly results\" OR dividend OR filing) when:7d")
                add("\"$ticker\" (NSE OR BSE OR results OR dividend OR \"board meeting\") when:14d")
            }
        }

        val collected = LinkedHashMap<String, StockNewsArticle>()
        for (query in queryList) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://news.google.com/rss/search?q=$encoded&hl=en-IN&gl=IN&ceid=IN:en"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "application/rss+xml, application/xml, text/xml")
                .build()
            val xmlText = runCatching {
                NetworkModule.rssHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            }.getOrNull() ?: continue

            val parsed = parseGoogleNewsRssItems(
                xmlText = xmlText,
                ticker = ticker,
                companyTokens = companyTokens
            )
            for (art in parsed) {
                val key = art.title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), " ").trim().take(68)
                if (key !in collected) {
                    collected[key] = art
                }
            }
            if (collected.size >= 6) break
        }
        return collected.values.sortedByDescending { it.publishedAtSec }.take(8)
    }

    private fun parseGoogleNewsRssItems(
        xmlText: String,
        ticker: String,
        companyTokens: List<String>
    ): List<StockNewsArticle> {
        val results = mutableListOf<StockNewsArticle>()
        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xmlText))

            var inItem = false
            var currentTag = ""
            var title = ""
            var link = ""
            var pubDate = ""
            var sourceName = ""

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.orEmpty().lowercase(Locale.US)
                        if (tag == "item") {
                            inItem = true
                            title = ""
                            link = ""
                            pubDate = ""
                            sourceName = ""
                        } else if (inItem) {
                            currentTag = tag
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inItem) {
                            val text = parser.text.orEmpty()
                            when (currentTag) {
                                "title" -> title += text
                                "link" -> link += text
                                "pubdate" -> pubDate += text
                                "source" -> sourceName += text
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = parser.name.orEmpty().lowercase(Locale.US)
                        if (tag == "item" && inItem) {
                            inItem = false
                            val rawTitle = title.trim()
                            val cleanedTitle = if (sourceName.isNotBlank() && rawTitle.endsWith(" - $sourceName")) {
                                rawTitle.removeSuffix(" - $sourceName").trim()
                            } else {
                                rawTitle
                            }
                            if (cleanedTitle.length >= 10 && isTextRelevantToStock(cleanedTitle, ticker, companyTokens)) {
                                val epochSec = parseRssDateEpochSec(pubDate.trim()) ?: 0L
                                val isFiling = isOfficialFilingHeadline(cleanedTitle, sourceName, link)
                                val (sentiment, score) = NewsSentimentAnalyzer.scoreHeadline(cleanedTitle)
                                val category = if (isFiling) inferFilingCategory(cleanedTitle) else ""
                                results.add(
                                    StockNewsArticle(
                                        id = "gnrss_${ticker}_${results.size}_${cleanedTitle.hashCode()}",
                                        title = cleanedTitle,
                                        publisher = sourceName.trim().ifBlank { if (isFiling) "NSE Announcement" else "Google News" },
                                        link = normalizeExternalUrl(link),
                                        publishedAtSec = epochSec,
                                        sentiment = sentiment,
                                        sentimentScore = score,
                                        sourceType = if (isFiling) NewsFeedSourceType.NSE_FILING else NewsFeedSourceType.NEWS,
                                        category = category
                                    )
                                )
                            }
                        }
                        if (tag == currentTag) currentTag = ""
                    }
                }
                eventType = parser.next()
                if (results.size >= 10) break
            }
        }
        return results
    }

    suspend fun fetchCorporateAnnouncements(
        symbol: String,
        forceRefresh: Boolean = false
    ): List<CorporateAnnouncement> = withContext(Dispatchers.IO) {
        val clean = symbol.trim().uppercase(Locale.US)
        val ticker = clean.substringBefore('.').trim()
        if (ticker.isBlank()) return@withContext emptyList()
        // BSE-only numeric scrip codes do not exist on NSE corporate announcements endpoint
        if (clean.endsWith(".BO") && ticker.all { it.isDigit() }) {
            return@withContext emptyList()
        }

        val now = System.currentTimeMillis()
        val cached = announcementsCache[ticker]
        if (!forceRefresh && cached != null) {
            val fresh = if (cached.second.isNotEmpty()) {
                !DataFreshnessPolicy.shouldFetch(ticker, DataTier.TIER_5_ANNOUNCEMENTS, now, lastFetchedOverride = cached.first)
            } else {
                (now - cached.first) < EMPTY_NEWS_CACHE_TTL_MS
            }
            if (fresh) {
                return@withContext cached.second
            }
        }

        val fetched = withTimeoutOrNull(6_000L) {
            val warmReq = Request.Builder()
                .url("https://www.nseindia.com/get-quotes/equity?symbol=${URLEncoder.encode(ticker, "UTF-8")}")
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            runCatching { sessionClient.newCall(warmReq).execute().use { it.body?.close() } }

            val url = "https://www.nseindia.com/api/corporate-announcements?index=equities&symbol=${URLEncoder.encode(ticker, "UTF-8")}"
            val raw = executeNseGet(url) ?: return@withTimeoutOrNull emptyList()
            runCatching { parseNseAnnouncementsJson(raw, ticker) }.getOrDefault(emptyList())
        }.orEmpty()

        announcementsCache[ticker] = now to fetched
        if (fetched.isNotEmpty()) {
            DataFreshnessPolicy.markFetched(ticker, DataTier.TIER_5_ANNOUNCEMENTS, now)
        }
        fetched
    }

    private fun resolveShareholding(
        nseData: ShareholdingPatternData?,
        qStats: ParsedYahooQuoteStats?
    ): ShareholdingPatternData {
        if (nseData != null) return nseData
        if (qStats != null && (qStats.insidersHeldPct != null || qStats.institutionsHeldPct != null)) {
            val promoterLatest = qStats.insidersHeldPct?.coerceIn(0.0, 100.0)
            val instLatest = qStats.institutionsHeldPct?.coerceIn(0.0, 100.0)
            val publicLatest = if (promoterLatest != null && instLatest != null) {
                (100.0 - promoterLatest - instLatest).coerceIn(0.0, 100.0)
            } else null
            return ShareholdingPatternData(
                latestQuarterLabel = "Latest",
                previousQuarterLabel = null,
                sourceLabel = "Yahoo Holders (FII/DII combined under Inst.)",
                rows = listOf(
                    ShareholdingRow("Promoter", promoterLatest, null, null),
                    ShareholdingRow("FII", null, null, null),
                    ShareholdingRow("DII", null, null, null),
                    ShareholdingRow("Public", publicLatest, null, null)
                )
            )
        }
        return ShareholdingPatternData(
            latestQuarterLabel = null,
            previousQuarterLabel = null,
            sourceLabel = "Historical quarterly shareholding unavailable",
            rows = ShareholdingPatternData.defaultEmptyShareholdingRows()
        )
    }

    private data class TvDetailValues(
        val marketCapCr: Long?,
        val peRatio: Double?,
        val pbRatio: Double?,
        val roePct: Double?,
        val roicPct: Double?,
        val debtToEquity: Double?,
        val opmPct: Double?,
        val npmPct: Double?,
        val ebitdaCr: Double?,
        val totalRevenueCr: Double?,
        val ebitdaMarginPct: Double?,
        val evToEbitda: Double?,
        val epsDilutedTtm: Double?,
        val currentRatio: Double?,
        val divYieldPct: Double?,
        val revQoqPct: Double?,
        val revQoyPct: Double?,
        val revTtmPct: Double?,
        val patQoqPct: Double?,
        val patQoyPct: Double?,
        val patTtmPct: Double?,
        val epsQoqPct: Double?,
        val epsQoyPct: Double?,
        val epsTtmPct: Double?,
        val ebitdaQoqPct: Double?,
        val ebitdaQoyPct: Double?,
        val ebitdaTtmPct: Double?,
        val revYoyFyPct: Double? = null,
        val ebitdaYoyFyPct: Double? = null,
        val patYoyFyPct: Double? = null,
        val epsYoyFyPct: Double? = null,
        val beta: Double? = null
    )

    private val peerOpmCache = ConcurrentHashMap<String, Pair<Long, Double>>()

    private suspend fun fetchTradingViewDetailRow(symbol: String): TvDetailValues? {
        val clean = symbol.trim().uppercase(Locale.US)
        val tvTicker = when {
            clean.endsWith(".NS") -> "NSE:${clean.removeSuffix(".NS")}"
            clean.endsWith(".BO") -> "BSE:${clean.removeSuffix(".BO")}"
            else -> "NSE:$clean"
        }
        val columnTiers = listOf(
            ScannerColumns.DetailMetrics.columns,
            ScannerColumns.DetailMetrics.baseExtendedColumns,
            ScannerColumns.DetailMetrics.coreColumns
        )
        var activeCols: List<String> = ScannerColumns.DetailMetrics.columns
        var response: com.example.data.remote.TradingViewScanResponse? = null
        for (tierCols in columnTiers) {
            val candidate = runCatching {
                scannerApi.scanIndiaStocks(
                    TradingViewScanRequest(
                        filter = emptyList(),
                        symbols = TradingViewSymbols(tickers = listOf(tvTicker)),
                        columns = tierCols,
                        range = listOf(0, 1)
                    )
                )
            }.getOrNull()
            if (candidate != null && !candidate.data.isNullOrEmpty()) {
                response = candidate
                activeCols = tierCols
                break
            }
        }
        val cols = response?.data?.firstOrNull()?.d ?: return null
        val colIndex = activeCols.withIndex().associate { it.value to it.index }
        fun num(name: String): Double? {
            val idx = colIndex[name] ?: return null
            return (cols.getOrNull(idx) as? Number)?.toDouble()?.takeIf { it.isFinite() }
        }
        val ebitdaCr = num("ebitda")?.let { it / 10_000_000.0 }
        val totalRevenueCr = num("total_revenue")?.let { it / 10_000_000.0 }
        val ebitdaMarginPct = FinancialAnalysisCalculator.computeEbitdaMarginPct(
            ebitda = ebitdaCr,
            revenue = totalRevenueCr,
            directEbitdaMarginPct = num("ebitda_margin_ttm")
        )
        return TvDetailValues(
            marketCapCr = num("market_cap_basic")?.takeIf { it > 0.0 }?.let { (it / 10_000_000.0).toLong() },
            peRatio = num("price_earnings_ttm")?.takeIf { it > 0.0 && it < 1000.0 },
            pbRatio = num("price_book_fq")?.takeIf { it > 0.0 },
            roePct = num("return_on_equity"),
            roicPct = num("return_on_invested_capital"),
            debtToEquity = num("debt_to_equity")?.takeIf { it >= 0.0 },
            opmPct = num("operating_margin_ttm") ?: num("operating_margin"),
            npmPct = num("net_margin_ttm") ?: num("net_margin"),
            ebitdaCr = ebitdaCr,
            totalRevenueCr = totalRevenueCr,
            ebitdaMarginPct = ebitdaMarginPct,
            evToEbitda = num("enterprise_value_ebitda_ttm")?.takeIf { it > 0.0 },
            epsDilutedTtm = num("earnings_per_share_diluted_ttm"),
            currentRatio = num("current_ratio")?.takeIf { it > 0.0 },
            divYieldPct = num("dividend_yield_recent")?.takeIf { it >= 0.0 },
            revQoqPct = num("total_revenue_qoq_growth_fq"),
            revQoyPct = num("total_revenue_yoy_growth_fq"),
            revTtmPct = num("total_revenue_yoy_growth_ttm"),
            patQoqPct = num("net_income_qoq_growth_fq"),
            patQoyPct = num("net_income_yoy_growth_fq"),
            patTtmPct = num("net_income_yoy_growth_ttm") ?: num("net_income_ttm_growth"),
            epsQoqPct = num("earnings_per_share_diluted_qoq_growth_fq"),
            epsQoyPct = num("earnings_per_share_diluted_yoy_growth_fq"),
            epsTtmPct = num("earnings_per_share_diluted_yoy_growth_ttm"),
            ebitdaQoqPct = num("operating_income_qoq_growth_fq") ?: num("ebitda_qoq_growth_fq"),
            ebitdaQoyPct = num("operating_income_yoy_growth_fq") ?: num("ebitda_yoy_growth_fq"),
            ebitdaTtmPct = num("operating_income_yoy_growth_ttm") ?: num("ebitda_yoy_growth_ttm"),
            revYoyFyPct = num("total_revenue_yoy_growth_fy"),
            ebitdaYoyFyPct = num("operating_income_yoy_growth_fy") ?: num("ebitda_yoy_growth_fy"),
            patYoyFyPct = num("net_income_yoy_growth_fy"),
            epsYoyFyPct = num("earnings_per_share_diluted_yoy_growth_fy"),
            beta = num("beta_1_year")?.takeIf { it.isFinite() }
        )
    }

    /**
     * Fetches genuine Operating Margin (OPM %) for a small list of sector peer stocks in a single
     * TradingView India Scanner batch call, with 15-minute caching.
     */
    suspend fun fetchPeerOperatingMargins(
        symbols: List<String>,
        forceRefresh: Boolean = false
    ): Map<String, Double> = withContext(Dispatchers.IO) {
        val uniqueSymbols = symbols.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (uniqueSymbols.isEmpty()) return@withContext emptyMap()

        val now = System.currentTimeMillis()
        val result = LinkedHashMap<String, Double>()
        val tvToOriginal = LinkedHashMap<String, String>()

        for (sym in uniqueSymbols) {
            val cached = peerOpmCache[sym]
            if (!forceRefresh && cached != null && (now - cached.first) < PEER_CACHE_TTL_MS) {
                result[sym] = cached.second
                continue
            }
            val deepOpm = deepCache[sym]?.metrics?.opmPct?.takeIf { it.isFinite() && it in -150.0..150.0 }
            if (!forceRefresh && deepOpm != null) {
                peerOpmCache[sym] = now to deepOpm
                result[sym] = deepOpm
                continue
            }
            val clean = sym.uppercase(Locale.US)
            val tvTicker = when {
                clean.endsWith(".NS") -> "NSE:${clean.removeSuffix(".NS")}"
                clean.endsWith(".BO") -> "BSE:${clean.removeSuffix(".BO")}"
                else -> "NSE:$clean"
            }
            tvToOriginal[tvTicker] = sym
        }

        if (tvToOriginal.isEmpty()) return@withContext result

        val opmColumns = listOf("name", "operating_margin_ttm", "operating_margin")
        val response = runCatching {
            withTimeoutOrNull(8_000L) {
                scannerApi.scanIndiaStocks(
                    TradingViewScanRequest(
                        filter = emptyList(),
                        symbols = TradingViewSymbols(tickers = tvToOriginal.keys.toList()),
                        columns = opmColumns,
                        range = listOf(0, tvToOriginal.size)
                    )
                )
            }
        }.getOrNull() ?: runCatching {
            withTimeoutOrNull(6_000L) {
                scannerApi.scanIndiaStocks(
                    TradingViewScanRequest(
                        filter = emptyList(),
                        symbols = TradingViewSymbols(tickers = tvToOriginal.keys.toList()),
                        columns = listOf("name", "operating_margin_ttm"),
                        range = listOf(0, tvToOriginal.size)
                    )
                )
            }
        }.getOrNull()

        response?.data.orEmpty().forEach { row ->
            val tvSymbol = row.s?.trim()?.uppercase(Locale.US) ?: return@forEach
            val originalSymbol = tvToOriginal[tvSymbol]
                ?: tvToOriginal.entries.firstOrNull { (k, _) ->
                    k.substringAfter(':').equals(tvSymbol.substringAfter(':'), ignoreCase = true)
                }?.value
                ?: return@forEach
            val cols = row.d ?: return@forEach
            fun num(idx: Int): Double? = (cols.getOrNull(idx) as? Number)?.toDouble()?.takeIf { it.isFinite() && it in -150.0..150.0 }
            val opm = num(1) ?: num(2) ?: return@forEach
            peerOpmCache[originalSymbol] = now to opm
            result[originalSymbol] = opm
        }

        result
    }

    /**
     * Fetches genuine Market Cap (Cr), P/E Ratio (TTM), and Dividend Yield (%) for a small list
     * of NSE/BSE stocks in a single TradingView Scanner batch call, with 15-minute caching.
     */
    suspend fun fetchPeerValuationMetrics(
        symbols: List<String>,
        forceRefresh: Boolean = false
    ): Map<String, PeerValuationSnapshot> = withContext(Dispatchers.IO) {
        val uniqueSymbols = symbols.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (uniqueSymbols.isEmpty()) return@withContext emptyMap()

        val now = System.currentTimeMillis()
        val result = LinkedHashMap<String, PeerValuationSnapshot>()
        val tvToOriginal = LinkedHashMap<String, String>()

        for (sym in uniqueSymbols) {
            val cached = peerValuationCache[sym]
            if (!forceRefresh && cached != null && (now - cached.first) < PEER_CACHE_TTL_MS) {
                result[sym] = cached.second
                continue
            }
            val deepCached = deepCache[sym]?.metrics
            if (!forceRefresh && deepCached != null &&
                (deepCached.marketCapCr != null || deepCached.peRatio != null || deepCached.dividendYieldPct != null)
            ) {
                val snap = PeerValuationSnapshot(
                    marketCapCr = deepCached.marketCapCr,
                    peRatio = deepCached.peRatio,
                    dividendYieldPct = deepCached.dividendYieldPct
                )
                peerValuationCache[sym] = now to snap
                result[sym] = snap
                continue
            }
            val clean = sym.uppercase(Locale.US)
            val tvTicker = when {
                clean.endsWith(".NS") -> "NSE:${clean.removeSuffix(".NS")}"
                clean.endsWith(".BO") -> "BSE:${clean.removeSuffix(".BO")}"
                else -> "NSE:$clean"
            }
            tvToOriginal[tvTicker] = sym
        }

        if (tvToOriginal.isEmpty()) return@withContext result

        val peerColumns = listOf(
            "name",
            "market_cap_basic",
            "price_earnings_ttm",
            "dividend_yield_recent"
        )
        val response = runCatching {
            withTimeoutOrNull(8_000L) {
                scannerApi.scanIndiaStocks(
                    TradingViewScanRequest(
                        filter = emptyList(),
                        symbols = TradingViewSymbols(tickers = tvToOriginal.keys.toList()),
                        columns = peerColumns,
                        range = listOf(0, tvToOriginal.size)
                    )
                )
            }
        }.getOrNull()

        response?.data.orEmpty().forEach { row ->
            val tvSymbol = row.s?.trim()?.uppercase(Locale.US) ?: return@forEach
            val originalSymbol = tvToOriginal[tvSymbol]
                ?: tvToOriginal.entries.firstOrNull { (k, _) ->
                    k.substringAfter(':').equals(tvSymbol.substringAfter(':'), ignoreCase = true)
                }?.value
                ?: return@forEach
            val cols = row.d ?: return@forEach
            fun num(idx: Int): Double? = (cols.getOrNull(idx) as? Number)?.toDouble()?.takeIf { it.isFinite() }
            val mcapCr = num(1)?.takeIf { it > 0.0 }?.let { (it / 10_000_000.0).toLong() }
            val pe = num(2)?.takeIf { it > 0.0 && it < 1000.0 }
            val divYield = num(3)?.takeIf { it >= 0.0 && it < 100.0 }
            val snap = PeerValuationSnapshot(
                marketCapCr = mcapCr,
                peRatio = pe,
                dividendYieldPct = divYield
            )
            peerValuationCache[originalSymbol] = now to snap
            result[originalSymbol] = snap
        }

        result
    }

    private suspend fun fetchYahooTimeseries(symbol: String): ParsedYahooTimeseries? {
        val nowSec = System.currentTimeMillis() / 1000L
        val period1 = nowSec - (7L * 365L * 86_400L)
        val period2 = nowSec + 86_400L
        val types = listOf(
            "annualTotalRevenue",
            "quarterlyTotalRevenue",
            "annualOperatingIncome",
            "quarterlyOperatingIncome",
            "annualEBIT",
            "quarterlyEBIT",
            "annualNetIncome",
            "quarterlyNetIncome",
            "annualDilutedEPS",
            "quarterlyDilutedEPS",
            "annualEBITDA",
            "quarterlyEBITDA",
            "annualReconciledDepreciation",
            "quarterlyReconciledDepreciation",
            "annualDepreciationAndAmortization",
            "quarterlyDepreciationAndAmortization",
            "annualDepreciationAndAmortizationInIncomeStatement",
            "quarterlyDepreciationAndAmortizationInIncomeStatement",
            "annualTotalAssets",
            "annualCurrentLiabilities",
            "annualTotalDebt",
            "annualStockholdersEquity",
            "quarterlyTotalAssets",
            "quarterlyCurrentLiabilities",
            "quarterlyTotalDebt",
            "quarterlyStockholdersEquity"
        ).joinToString(",")

        val encodedSymbol = URLEncoder.encode(symbol, "UTF-8")
        val url = "https://query2.finance.yahoo.com/ws/fundamentals-timeseries/v1/finance/timeseries/$encodedSymbol" +
            "?lang=en-US&region=IN&symbol=$encodedSymbol&padTimeSeries=true&type=$types&merge=false&period1=$period1&period2=$period2"

        val bodyText = runCatching {
            yahooFallbackApi.getRawJson(url).use { it.string() }
        }.getOrElse { err ->
            Log.d(TAG, "Yahoo timeseries unavailable for $symbol: ${err.message}")
            null
        } ?: return null

        return withContext(Dispatchers.Default) {
            runCatching { parseYahooTimeseriesJson(bodyText) }.getOrNull()
        }
    }

    private suspend fun fetchYahooQuoteSummaryStats(symbol: String): ParsedYahooQuoteStats? {
        val encodedSymbol = URLEncoder.encode(symbol, "UTF-8")
        val modules = "defaultKeyStatistics,financialData,summaryDetail,majorHoldersBreakdown,incomeStatementHistory,incomeStatementHistoryQuarterly,recommendationTrend"
        val urlWithoutCrumb = "https://query2.finance.yahoo.com/v10/finance/quoteSummary/$encodedSymbol?modules=$modules"

        val directBody = executeSimpleGet(urlWithoutCrumb)
        if (directBody != null) {
            val parsed = runCatching { parseYahooQuoteSummaryJson(directBody) }.getOrNull()
            if (parsed != null) return parsed
        }

        val crumb = ensureYahooCrumb() ?: return null
        val urlWithCrumb = "https://query1.finance.yahoo.com/v10/finance/quoteSummary/$encodedSymbol?modules=$modules&crumb=${URLEncoder.encode(crumb, "UTF-8")}"
        val body = executeSimpleGet(urlWithCrumb) ?: return null
        return runCatching { parseYahooQuoteSummaryJson(body) }.getOrNull()
    }

    /**
     * Fetches live Analyst Rating consensus for [symbol] using a 24-hour Room-backed TTL:
     * 1) Primary: Yahoo Finance `quoteSummary?modules=financialData,recommendationTrend` (.NS / .BO)
     * 2) Fallback: TradingView India Scanner (`analystConsensusColumns`)
     * Writes results directly into [AnalystRatingHub] (and Room `analyst_rating_cache`).
     * Never throws on transient errors; keeps the last known cached rating intact.
     */
    suspend fun fetchLiveAnalystRating(
        symbol: String,
        forceRefresh: Boolean = false
    ): AnalystRatingSnapshot? = withContext(Dispatchers.IO) {
        val cleanSym = symbol.trim().uppercase(Locale.US)
        if (cleanSym.isBlank()) return@withContext null
        val now = System.currentTimeMillis()
        if (!forceRefresh && !AnalystRatingHub.needsLiveRefresh(cleanSym, now)) {
            return@withContext AnalystRatingHub.resolve(AnalystRatingHub.ratings.value, cleanSym)
        }
        AnalystRatingHub.setSymbolRefreshing(cleanSym, true)
        try {
            val baseTicker = cleanSym.substringAfter(':').substringBefore('.')
            val yahooCandidates = if (cleanSym.endsWith(".BO")) {
                listOf(cleanSym, "$baseTicker.NS")
            } else {
                listOf(
                    if (cleanSym.endsWith(".NS")) cleanSym else "$baseTicker.NS",
                    "$baseTicker.BO"
                )
            }.distinct()

            var resolved: AnalystRatingSnapshot? = null
            for (cand in yahooCandidates) {
                val stats = withTimeoutOrNull(7_000L) { fetchYahooQuoteSummaryStats(cand) }
                if (stats != null) {
                    val snap = AnalystRatingHub.fromYahooQuoteSummary(
                        symbol = cleanSym,
                        recommendationKey = stats.recommendationKey,
                        recommendationMean = stats.recommendationMean,
                        numberOfAnalystOpinions = stats.numberOfAnalystOpinions,
                        strongBuy = stats.recStrongBuy,
                        buy = stats.recBuy,
                        hold = stats.recHold,
                        sell = stats.recSell,
                        strongSell = stats.recStrongSell,
                        fetchedAtMillis = System.currentTimeMillis(),
                        targetMeanPrice = stats.targetMeanPrice
                    )
                    if (snap != null) {
                        resolved = snap
                        break
                    }
                }
            }

            // Secondary fallback: TradingView India Scanner endpoint (already configured in app)
            if (resolved == null) {
                resolved = fetchTradingViewAnalystRatingFallback(cleanSym, baseTicker)
            }

            if (resolved != null) {
                AnalystRatingHub.upsertAll(listOf(resolved), forcePersist = true)
            } else {
                AnalystRatingHub.recordCoverageMiss(cleanSym, System.currentTimeMillis())
            }
            resolved ?: AnalystRatingHub.resolve(AnalystRatingHub.ratings.value, cleanSym)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            AnalystRatingHub.resolve(AnalystRatingHub.ratings.value, cleanSym)
        } finally {
            AnalystRatingHub.setSymbolRefreshing(cleanSym, false)
        }
    }

    /**
     * Throttled batched refresh for Portfolio, Watchlist, New Stocks Watchlist, and Peer Comparison.
     * Respects the 24-hour TTL per symbol unless [forceRefresh] is true.
     */
    suspend fun fetchLiveAnalystRatingsBatch(
        symbols: List<String>,
        maxConcurrency: Int = 3,
        maxBatchSize: Int = 30,
        forceRefresh: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val eligible = symbols
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotBlank() }
            .distinctBy { it.substringBefore('.') }
            .filter { forceRefresh || AnalystRatingHub.needsLiveRefresh(it, now) }
            .take(maxBatchSize)
        if (eligible.isEmpty()) return@withContext

        val sem = Semaphore(maxConcurrency.coerceIn(1, 5))
        coroutineScope {
            eligible.map { sym ->
                async {
                    sem.withPermit {
                        fetchLiveAnalystRating(sym, forceRefresh = forceRefresh)
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun fetchTradingViewAnalystRatingFallback(
        normalizedSymbol: String,
        baseTicker: String
    ): AnalystRatingSnapshot? = runCatching {
        val tvTickers = if (normalizedSymbol.endsWith(".BO")) {
            listOf("BSE:$baseTicker", "NSE:$baseTicker")
        } else {
            listOf("NSE:$baseTicker", "BSE:$baseTicker")
        }
        val columns = listOf(
            "name",
            "recommendation_mark",
            "recommendation_buy",
            "recommendation_over",
            "recommendation_hold",
            "recommendation_under",
            "recommendation_sell",
            "recommendation_total"
        )
        val req = TradingViewScanRequest(
            filter = emptyList(),
            symbols = TradingViewSymbols(tickers = tvTickers),
            columns = columns,
            range = listOf(0, tvTickers.size)
        )
        val resp = withTimeoutOrNull(6_000L) { scannerApi.scanIndiaStocks(req) } ?: return null
        val row = resp.data.orEmpty().firstOrNull { !it.d.isNullOrEmpty() } ?: return null
        val vals = row.d ?: return null
        fun dbl(idx: Int): Double? = (vals.getOrNull(idx) as? Number)?.toDouble()?.takeIf { it.isFinite() }
        fun intVal(idx: Int): Int = (vals.getOrNull(idx) as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
        AnalystRatingHub.fromTradingViewBatch(
            symbol = normalizedSymbol,
            mark = dbl(1),
            strongBuy = intVal(2),
            buy = intVal(3),
            hold = intVal(4),
            sell = intVal(5),
            strongSell = intVal(6),
            total = intVal(7),
            fetchedAtMillis = System.currentTimeMillis()
        )
    }.getOrNull()

    private suspend fun ensureYahooCrumb(): String? {
        val now = System.currentTimeMillis()
        cachedYahooCrumb?.takeIf { now - cachedYahooCrumbAtMillis < CRUMB_TTL_MS }?.let { return it }
        return crumbMutex.withLock {
            val recheck = cachedYahooCrumb?.takeIf { System.currentTimeMillis() - cachedYahooCrumbAtMillis < CRUMB_TTL_MS }
            if (recheck != null) return@withLock recheck

            runCatching {
                executeSimpleGet("https://fc.yahoo.com")
                val crumb = executeSimpleGet("https://query1.finance.yahoo.com/v1/test/getcrumb")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.startsWith("<") }
                if (crumb != null) {
                    cachedYahooCrumb = crumb
                    cachedYahooCrumbAtMillis = System.currentTimeMillis()
                }
                crumb
            }.getOrNull()
        }
    }

    private suspend fun ensureNseSessionWarmed(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastNseWarmAtMillis) < NSE_WARM_TTL_MS) return
        nseWarmMutex.withLock {
            val recheck = System.currentTimeMillis()
            if (!force && (recheck - lastNseWarmAtMillis) < NSE_WARM_TTL_MS) return@withLock
            // 1. Always warm NSE homepage first to receive valid Akamai/bm_sv session cookies.
            val homeReq = Request.Builder()
                .url("https://www.nseindia.com")
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            runCatching { sessionClient.newCall(homeReq).execute().use { it.body?.close() } }
            val warmReq = Request.Builder()
                .url("https://www.nseindia.com/companies-listing/corporate-filings-shareholding-pattern")
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Referer", "https://www.nseindia.com/")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            runCatching { sessionClient.newCall(warmReq).execute().use { it.body?.close() } }
            lastNseWarmAtMillis = System.currentTimeMillis()
        }
    }

    private suspend fun fetchNseShareholding(ticker: String): ShareholdingPatternData? = coroutineScope {
        if (ticker.isBlank()) return@coroutineScope null
        ensureNseSessionWarmed(force = false)

        val masterUrl = "https://www.nseindia.com/api/corporate-share-holdings-master?index=equities&symbol=${URLEncoder.encode(ticker, "UTF-8")}"
        val masterJson = executeNseGet(masterUrl) ?: run {
            ensureNseSessionWarmed(force = true)
            executeNseGet(masterUrl)
        }
        val nseData = if (!masterJson.isNullOrBlank()) {
            val records = runCatching { parseNseShareholdingMasterRecords(masterJson) }.getOrNull()
            if (!records.isNullOrEmpty()) {
                val latestRec = records[0]
                val prevRec = records.getOrNull(1)
                val latestSplitDeferred = async {
                    if (latestRec.fii != null && latestRec.dii != null) null else fetchQuarterSplit(latestRec)
                }
                val prevSplitDeferred = async {
                    if (prevRec == null || (prevRec.fii != null && prevRec.dii != null)) null else fetchQuarterSplit(prevRec)
                }
                buildShareholdingDataFromMasterAndSplits(
                    latest = latestRec,
                    prev = prevRec,
                    latestSplit = latestSplitDeferred.await(),
                    prevSplit = prevSplitDeferred.await()
                )
            } else null
        } else null

        val nseFii = nseData?.rows?.firstOrNull { it.holderGroup.equals("FII", ignoreCase = true) }?.latestPct
        val nseDii = nseData?.rows?.firstOrNull { it.holderGroup.equals("DII", ignoreCase = true) }?.latestPct
        val nseHasAnyQoq = nseData?.rows?.any {
            (it.holderGroup.equals("Promoter", true) || it.holderGroup.equals("FII", true) || it.holderGroup.equals("DII", true)) &&
                it.latestPct != null && it.previousPct != null
        } == true
        val nseIncomplete = nseData == null ||
            !nseHasAnyQoq ||
            nseFii == null ||
            nseDii == null ||
            (nseFii < 0.5 && nseDii < 0.5)

        if (!nseIncomplete) {
            return@coroutineScope nseData
        }

        // Fallback: Screener.in #shareholding HTML table (fixes symbols like OIL returning incomplete/tiny splits)
        val screenerFallback = runCatching { fetchScreenerShareholdingFallback(ticker) }.getOrNull()
        if (screenerFallback != null) {
            if (nseData == null) return@coroutineScope screenerFallback
            val mergedRows = nseData.rows.map { nseRow ->
                val scRow = screenerFallback.rows.firstOrNull { it.holderGroup.equals(nseRow.holderGroup, ignoreCase = true) }
                val nseWeak = nseRow.latestPct == null ||
                    ((nseRow.holderGroup.equals("FII", true) || nseRow.holderGroup.equals("DII", true)) && (nseRow.latestPct ?: 0.0) < 0.5 && (scRow?.latestPct ?: 0.0) >= 0.5)
                if (nseWeak && scRow?.latestPct != null) scRow else nseRow
            }
            return@coroutineScope nseData.copy(
                latestQuarterLabel = nseData.latestQuarterLabel ?: screenerFallback.latestQuarterLabel,
                previousQuarterLabel = nseData.previousQuarterLabel ?: screenerFallback.previousQuarterLabel,
                sourceLabel = "NSE / Screener.in Shareholding",
                rows = mergedRows
            )
        }
        return@coroutineScope nseData
    }

    private fun fetchScreenerShareholdingFallback(ticker: String): ShareholdingPatternData? {
        val clean = tickerKey(ticker)
        if (clean.isEmpty()) return null
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val urls = listOf(
            "https://www.screener.in/company/$encoded/",
            "https://www.screener.in/company/$encoded/consolidated/"
        )
        for (url in urls) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            val html = runCatching {
                sessionClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            }.getOrNull()
            if (html.isNullOrBlank()) continue
            val parsed = runCatching {
                com.example.data.network.FinancialDataParser.parseScreenerShareholdingOnly(html)
            }.getOrNull() ?: continue
            if (parsed.promoterLatest == null && parsed.fiiLatest == null && parsed.diiLatest == null) continue
            val rows = listOf(
                FinancialAnalysisCalculator.buildShareholdingRow("Promoter", parsed.promoterLatest, parsed.promoterPrev),
                FinancialAnalysisCalculator.buildShareholdingRow("FII", parsed.fiiLatest, parsed.fiiPrev),
                FinancialAnalysisCalculator.buildShareholdingRow("DII", parsed.diiLatest, parsed.diiPrev),
                FinancialAnalysisCalculator.buildShareholdingRow("Public", parsed.publicLatest, parsed.publicPrev)
            )
            return ShareholdingPatternData(
                latestQuarterLabel = parsed.currQuarter,
                previousQuarterLabel = parsed.prevQuarter,
                sourceLabel = "Screener.in Shareholding",
                rows = rows
            )
        }
        return null
    }

    private suspend fun fetchQuarterSplit(record: NseQuarterMasterRecord): ShareholdingQuarterSplit? {
        // 1. Primary: Official SEBI XBRL XML filing hosted on nsearchives.nseindia.com
        record.xbrlUrl?.takeIf { it.isNotBlank() }?.let { url ->
            val xml = executeNseXmlGet(url)
            if (!xml.isNullOrBlank()) {
                val parsed = runCatching { parseNseShareholdingXbrlXml(xml) }.getOrNull()
                if (parsed != null && (parsed.fiiPct != null || parsed.diiPct != null)) {
                    return parsed
                }
            }
        }

        // 2. Fallback: NSE corporate-share-holdings-equities JSON endpoint (Table III public split first, then general)
        record.ndsId?.takeIf { it.isNotBlank() }?.let { id ->
            val encodedId = URLEncoder.encode(id, "UTF-8")
            val candidateUrls = listOf(
                "https://www.nseindia.com/api/corporate-share-holdings-equities?ndsId=$encodedId&index=equities&type=public",
                "https://www.nseindia.com/api/corporate-share-holdings-equities?ndsId=$encodedId&index=equities"
            )
            for (url in candidateUrls) {
                val detailJson = executeNseGet(url)
                if (!detailJson.isNullOrBlank()) {
                    val parsed = runCatching { parseNseInstitutionSplitJson(detailJson) }.getOrNull()
                    if (parsed != null && (parsed.fiiPct != null || parsed.diiPct != null)) {
                        return parsed
                    }
                }
            }
        }
        return null
    }

    private fun executeSimpleGet(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            sessionClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }

    private fun executeNseGet(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "https://www.nseindia.com/companies-listing/corporate-filings-shareholding-pattern")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        return runCatching {
            sessionClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }

    private fun executeNseXmlGet(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "application/xml, text/xml, */*")
            .header("Referer", "https://www.nseindia.com/")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        return runCatching {
            sessionClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }

    private fun sumLatestFour(points: List<FinancialPeriodPoint>): Double? {
        val sorted = points.distinctBy { it.epochSeconds }.sortedByDescending { it.epochSeconds }
        if (sorted.size < 4) return null
        val top4 = sorted.subList(0, 4)
        for (i in 0 until top4.lastIndex) {
            val gapDays = (top4[i].epochSeconds - top4[i + 1].epochSeconds) / 86_400.0
            if (gapDays !in 60.0..135.0) return null
        }
        return top4.sumOf { it.value }
    }

    private fun latestValue(points: List<FinancialPeriodPoint>): Double? {
        return points.maxByOrNull { it.epochSeconds }?.value
    }

    /**
     * Computes actual margin trend delta (percentage points) by comparing latest period margin
     * against previous quarter and/or YoY quarter (or latest vs prior fiscal year) from genuine
     * Yahoo Fundamentals timeseries.
     */
    private fun computeSeriesMarginTrendDeltaPct(
        quarterlyNumerator: List<FinancialPeriodPoint>,
        quarterlyRevenue: List<FinancialPeriodPoint>,
        annualNumerator: List<FinancialPeriodPoint>,
        annualRevenue: List<FinancialPeriodPoint>
    ): Double? {
        fun matchedMargins(
            numSeries: List<FinancialPeriodPoint>,
            revSeries: List<FinancialPeriodPoint>
        ): List<Pair<Long, Double>> {
            if (numSeries.isEmpty() || revSeries.isEmpty()) return emptyList()
            val sortedNum = numSeries.distinctBy { it.epochSeconds }.sortedByDescending { it.epochSeconds }
            val sortedRev = revSeries.distinctBy { it.epochSeconds }.sortedByDescending { it.epochSeconds }
            val matched = ArrayList<Pair<Long, Double>>(sortedNum.size)
            for (n in sortedNum) {
                val r = sortedRev.minByOrNull { abs(it.epochSeconds - n.epochSeconds) } ?: continue
                if (abs(r.epochSeconds - n.epochSeconds) <= 20L * 86_400L && r.value > 0.0) {
                    val margin = (n.value / r.value) * 100.0
                    if (margin.isFinite() && margin in -200.0..200.0) {
                        matched.add(n.epochSeconds to margin)
                    }
                }
            }
            return matched
        }

        val qMargins = matchedMargins(quarterlyNumerator, quarterlyRevenue)
        if (qMargins.size >= 2) {
            val latest = qMargins[0]
            val deltas = ArrayList<Double>(2)
            // Previous quarter delta (~90 days prior)
            qMargins.drop(1).firstOrNull { (latest.first - it.first) in (60L * 86_400L)..(140L * 86_400L) }?.let { prevQ ->
                deltas.add((latest.second - prevQ.second).coerceIn(-35.0, 35.0))
            }
            // YoY quarter delta (~365 days prior)
            qMargins.drop(1).firstOrNull { (latest.first - it.first) in (320L * 86_400L)..(410L * 86_400L) }?.let { yoyQ ->
                deltas.add((latest.second - yoyQ.second).coerceIn(-35.0, 35.0))
            }
            if (deltas.isNotEmpty()) {
                return deltas.average().coerceIn(-35.0, 35.0)
            }
            // Fallback to most recent prior matched quarter if spacing differs slightly
            return (latest.second - qMargins[1].second).coerceIn(-35.0, 35.0)
        }

        val aMargins = matchedMargins(annualNumerator, annualRevenue)
        if (aMargins.size >= 2) {
            return (aMargins[0].second - aMargins[1].second).coerceIn(-35.0, 35.0)
        }
        return null
    }

    companion object {
        private const val TAG = "StockEnrichmentRepo"
        private const val FINANCIAL_CACHE_TTL_MS = DataFreshnessPolicy.TIER_4_QUARTERLY_TTL_MS
        private const val NEWS_CACHE_TTL_MS = DataFreshnessPolicy.TIER_5_NEWS_TTL_MS
        private const val EMPTY_NEWS_CACHE_TTL_MS = 2L * 60L * 1000L
        private const val ANNOUNCEMENTS_CACHE_TTL_MS = DataFreshnessPolicy.TIER_5_ANNOUNCEMENTS_TTL_MS
        private const val PEER_CACHE_TTL_MS = DataFreshnessPolicy.TIER_5_PEERS_TTL_MS
        private const val CRUMB_TTL_MS = 30L * 60L * 1000L
        private const val NSE_WARM_TTL_MS = 10L * 60L * 1000L
        private const val PDF_CACHE_TTL_MS = DataFreshnessPolicy.TIER_5_SHAREHOLDING_TTL_MS
        private const val PDF_NEGATIVE_CACHE_TTL_MS = 60L * 60L * 1000L
        private const val MAX_PDF_BATCH_SIZE = 10
        private const val PDF_PREFS_NAME = "shareholding_pdf_cache"
        private const val PDF_CACHE_KEY = "pdf_metrics_v1"
        private const val MAX_PERSISTED_PDF_ENTRIES = 600
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        private const val SS_DEBUG_TAG = "GROW_SS_DEBUG"
        private val ssDebugLoggedCount = java.util.concurrent.atomic.AtomicInteger(0)

        fun tickerKey(symbolOrTicker: String): String =
            com.example.domain.indicator.UnifiedScoreEngine.normalizeSymbol(symbolOrTicker)

        /**
         * Computes institutional + promoter shareholding PDF (Promoter% + FII% + DII%)
         * and QoQ change F% = sum of non-null holder QoQ splits from genuine NSE/SEBI or
         * Screener.in quarterly shareholding filings. Requires at least one holder split
         * with valid QoQ data so widely-held banks (missing Promoter) are never dropped.
         */
        fun computeShareholdingPdfMetric(
            data: ShareholdingPatternData,
            fetchedAtMillis: Long = System.currentTimeMillis()
        ): ShareholdingPdfMetric? {
            val promoterRow = data.rows.firstOrNull { it.holderGroup.equals("Promoter", ignoreCase = true) }
            val fiiRow = data.rows.firstOrNull { it.holderGroup.equals("FII", ignoreCase = true) }
            val diiRow = data.rows.firstOrNull { it.holderGroup.equals("DII", ignoreCase = true) }

            val promoterLatest = promoterRow?.latestPct?.takeIf { it.isFinite() }
            val promoterPrev = promoterRow?.previousPct?.takeIf { it.isFinite() }
            val fiiLatest = fiiRow?.latestPct?.takeIf { it.isFinite() }
            val fiiPrev = fiiRow?.previousPct?.takeIf { it.isFinite() }
            val diiLatest = diiRow?.latestPct?.takeIf { it.isFinite() }
            val diiPrev = diiRow?.previousPct?.takeIf { it.isFinite() }

            val promoterQoq = if (promoterLatest != null && promoterPrev != null) promoterLatest - promoterPrev else null
            val fiiQoq = if (fiiLatest != null && fiiPrev != null) fiiLatest - fiiPrev else null
            val diiQoq = if (diiLatest != null && diiPrev != null) diiLatest - diiPrev else null

            val nonNullQoqs = listOfNotNull(promoterQoq, fiiQoq, diiQoq)
            if (nonNullQoqs.isEmpty()) return null

            val latestPdf = listOfNotNull(promoterLatest, fiiLatest, diiLatest).sum()
            val prevPdf = listOfNotNull(promoterPrev, fiiPrev, diiPrev).sum()
            if (!latestPdf.isFinite() || !prevPdf.isFinite()) return null
            if (latestPdf !in 0.0..100.5 || prevPdf !in 0.0..100.5) return null

            val qoqChange = nonNullQoqs.sum()
            return ShareholdingPdfMetric(
                latestPdfPct = latestPdf,
                previousPdfPct = prevPdf,
                qoqChangePct = qoqChange,
                promoterLatestPct = promoterLatest,
                fiiLatestPct = fiiLatest,
                diiLatestPct = diiLatest,
                promoterPreviousPct = promoterPrev,
                fiiPreviousPct = fiiPrev,
                diiPreviousPct = diiPrev,
                promoterQoqPct = promoterQoq,
                fiiQoqPct = fiiQoq,
                diiQoqPct = diiQoq,
                latestQuarterLabel = data.latestQuarterLabel,
                previousQuarterLabel = data.previousQuarterLabel,
                fetchedAtMillis = fetchedAtMillis
            )
        }

        internal fun parseYahooTimeseriesJson(jsonText: String): ParsedYahooTimeseries {
            val root = JSONObject(jsonText)
            val tsContainer = root.optJSONObject("timeseries") ?: return ParsedYahooTimeseries(emptyMap())
            val results = tsContainer.optJSONArray("result") ?: return ParsedYahooTimeseries(emptyMap())
            val map = LinkedHashMap<String, List<FinancialPeriodPoint>>()

            for (i in 0 until results.length()) {
                val entry = results.optJSONObject(i) ?: continue
                val meta = entry.optJSONObject("meta")
                val typesArray = meta?.optJSONArray("type")
                val seriesKey = typesArray?.optString(0)?.takeIf { it.isNotBlank() } ?: continue
                val valuesArr = entry.optJSONArray(seriesKey) ?: continue
                val timestamps = entry.optJSONArray("timestamp")

                val points = mutableListOf<FinancialPeriodPoint>()
                for (j in 0 until valuesArr.length()) {
                    val item = valuesArr.optJSONObject(j) ?: continue
                    val rawVal = item.optJSONObject("reportedValue")?.optDouble("raw", Double.NaN)
                        ?: Double.NaN
                    if (!rawVal.isFinite()) continue
                    val asOfDate = item.optString("asOfDate", "")
                    val epoch = parseIsoDateEpochSec(asOfDate)
                        ?: timestamps?.optLong(j, -1L)?.takeIf { it > 0L }
                        ?: continue
                    points.add(FinancialPeriodPoint(epochSeconds = epoch, value = rawVal))
                }
                if (points.isNotEmpty()) {
                    map[seriesKey] = points
                }
            }
            return ParsedYahooTimeseries(map)
        }

        internal fun parseYahooQuoteSummaryJson(jsonText: String): ParsedYahooQuoteStats? {
            val root = JSONObject(jsonText)
            val qs = root.optJSONObject("quoteSummary") ?: return null
            val resArr = qs.optJSONArray("result") ?: return null
            val first = resArr.optJSONObject(0) ?: return null

            val stats = first.optJSONObject("defaultKeyStatistics")
            val fin = first.optJSONObject("financialData")
            val summary = first.optJSONObject("summaryDetail")
            val holders = first.optJSONObject("majorHoldersBreakdown")

            fun rawNum(obj: JSONObject?, key: String): Double? {
                if (obj == null || !obj.has(key) || obj.isNull(key)) return null
                val sub = obj.optJSONObject(key)
                val v = sub?.optDouble("raw", Double.NaN) ?: obj.optDouble(key, Double.NaN)
                return v.takeIf { it.isFinite() }
            }

            fun asPct(v: Double?): Double? {
                if (v == null) return null
                return if (abs(v) <= 1.0) v * 100.0 else v
            }

            val ebitdaCr = rawNum(fin, "ebitda")?.let { it / 10_000_000.0 }
            val totalRevenueCr = rawNum(fin, "totalRevenue")?.let { it / 10_000_000.0 }
            val ebitdaMarginPct = FinancialAnalysisCalculator.computeEbitdaMarginPct(
                ebitda = ebitdaCr,
                revenue = totalRevenueCr,
                directEbitdaMarginPct = asPct(rawNum(fin, "ebitdaMargins"))
            )

            val supplemental = LinkedHashMap<String, List<FinancialPeriodPoint>>()
            fun extractStatementSeries(moduleKey: String, prefix: String) {
                val mod = first.optJSONObject(moduleKey) ?: return
                val arr = mod.optJSONArray("incomeStatementHistory") ?: return
                val revPts = mutableListOf<FinancialPeriodPoint>()
                val opPts = mutableListOf<FinancialPeriodPoint>()
                val patPts = mutableListOf<FinancialPeriodPoint>()
                val epsPts = mutableListOf<FinancialPeriodPoint>()
                for (i in 0 until arr.length()) {
                    val stmt = arr.optJSONObject(i) ?: continue
                    val endDateObj = stmt.optJSONObject("endDate")
                    val epoch = endDateObj?.optLong("raw", -1L)?.takeIf { it > 0L }
                        ?: parseIsoDateEpochSec(endDateObj?.optString("fmt", "").orEmpty())
                        ?: continue
                    rawNum(stmt, "totalRevenue")?.let { revPts.add(FinancialPeriodPoint(epoch, it)) }
                    (rawNum(stmt, "operatingIncome") ?: rawNum(stmt, "ebit"))?.let { opPts.add(FinancialPeriodPoint(epoch, it)) }
                    rawNum(stmt, "netIncome")?.let { patPts.add(FinancialPeriodPoint(epoch, it)) }
                    rawNum(stmt, "dilutedEps")?.let { epsPts.add(FinancialPeriodPoint(epoch, it)) }
                }
                if (revPts.isNotEmpty()) supplemental["${prefix}TotalRevenue"] = revPts.sortedByDescending { it.epochSeconds }
                if (opPts.isNotEmpty()) supplemental["${prefix}OperatingIncome"] = opPts.sortedByDescending { it.epochSeconds }
                if (patPts.isNotEmpty()) supplemental["${prefix}NetIncome"] = patPts.sortedByDescending { it.epochSeconds }
                if (epsPts.isNotEmpty()) supplemental["${prefix}DilutedEPS"] = epsPts.sortedByDescending { it.epochSeconds }
            }
            extractStatementSeries("incomeStatementHistory", "annual")
            extractStatementSeries("incomeStatementHistoryQuarterly", "quarterly")

            val trendMod = first.optJSONObject("recommendationTrend")?.optJSONArray("trend")
            val currentTrend = trendMod?.optJSONObject(0)
            val recKey = fin?.optString("recommendationKey", "")?.takeIf { it.isNotBlank() }
            val recMean = rawNum(fin, "recommendationMean")
            val targetMeanPrice = rawNum(fin, "targetMeanPrice")?.takeIf { it.isFinite() && it > 0.0 }
            val recTotal = rawNum(fin, "numberOfAnalystOpinions")?.toInt() ?: 0

            return ParsedYahooQuoteStats(
                peRatio = rawNum(summary, "trailingPE"),
                pbRatio = rawNum(stats, "priceToBook"),
                roePct = asPct(rawNum(fin, "returnOnEquity")),
                opmPct = asPct(rawNum(fin, "operatingMargins")),
                npmPct = asPct(rawNum(fin, "profitMargins")),
                ebitdaCr = ebitdaCr,
                totalRevenueCr = totalRevenueCr,
                ebitdaMarginPct = ebitdaMarginPct,
                evToEbitda = rawNum(stats, "enterpriseToEbitda"),
                debtToEquity = rawNum(fin, "debtToEquity")?.let { if (it > 5.0) it / 100.0 else it },
                currentRatio = rawNum(fin, "currentRatio"),
                epsTtm = rawNum(stats, "trailingEps"),
                dividendYieldPct = asPct(rawNum(summary, "dividendYield")),
                insidersHeldPct = asPct(rawNum(holders, "insidersPercentHeld")),
                institutionsHeldPct = asPct(rawNum(holders, "institutionsPercentHeld")),
                beta = rawNum(stats, "beta") ?: rawNum(summary, "beta"),
                supplementalSeries = supplemental,
                recommendationKey = recKey,
                recommendationMean = recMean,
                targetMeanPrice = targetMeanPrice,
                numberOfAnalystOpinions = recTotal,
                recStrongBuy = currentTrend?.optInt("strongBuy", 0) ?: 0,
                recBuy = currentTrend?.optInt("buy", 0) ?: 0,
                recHold = currentTrend?.optInt("hold", 0) ?: 0,
                recSell = currentTrend?.optInt("sell", 0) ?: 0,
                recStrongSell = currentTrend?.optInt("strongSell", 0) ?: 0
            )
        }

        internal data class NseQuarterMasterRecord(
            val label: String,
            val epoch: Long,
            val promoter: Double?,
            val sebiTotalPublic: Double?,
            val fii: Double?,
            val dii: Double?,
            val ndsId: String?,
            val xbrlUrl: String?
        )

        internal data class ShareholdingQuarterSplit(
            val promoterPct: Double? = null,
            val fiiPct: Double? = null,
            val diiPct: Double? = null,
            val nonInstPublicPct: Double? = null
        )

        internal fun parseNseShareholdingMasterRecords(jsonText: String): List<NseQuarterMasterRecord> {
            val arr = JSONArray(jsonText)
            if (arr.length() == 0) return emptyList()

            fun optPct(obj: JSONObject, vararg keys: String): Double? {
                for (k in keys) {
                    if (!obj.has(k) || obj.isNull(k)) continue
                    val v = when (val raw = obj.get(k)) {
                        is Number -> raw.toDouble()
                        is String -> raw.trim().removeSuffix("%").toDoubleOrNull()
                        else -> null
                    }
                    if (v != null && v.isFinite() && v in 0.0..100.0) return v
                }
                return null
            }

            fun optUrl(obj: JSONObject, vararg keys: String): String? {
                for (k in keys) {
                    val raw = obj.optString(k, "").trim()
                    if (raw.isEmpty() || raw.equals("null", ignoreCase = true) || raw == "-") continue
                    return when {
                        raw.startsWith("http://") || raw.startsWith("https://") -> raw
                        raw.startsWith("//") -> "https:$raw"
                        raw.startsWith("/") -> "https://nsearchives.nseindia.com$raw"
                        else -> raw
                    }
                }
                return null
            }

            val entries = mutableListOf<NseQuarterMasterRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val dateStr = obj.optString("date", obj.optString("asOnDate", "")).trim()
                val epoch = parseNseDateEpochSec(dateStr) ?: (arr.length() - i).toLong()
                val promoter = optPct(obj, "pr_and_prgrp", "promoter", "promoterHolding")
                val pub = optPct(obj, "public_val", "public", "publicHolding")
                val fii = optPct(obj, "fii", "fiis", "fpi")
                val dii = optPct(obj, "dii", "diis")
                val ndsId = obj.optString("ndsId", obj.optString("recordId", "")).trim()
                    .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                val xbrlUrl = optUrl(obj, "xbrl", "xbrlUrl", "xbrl_file_link")
                if (promoter != null || pub != null || fii != null || dii != null) {
                    entries.add(
                        NseQuarterMasterRecord(
                            label = dateStr.ifBlank { "Q${i + 1}" },
                            epoch = epoch,
                            promoter = promoter,
                            sebiTotalPublic = pub,
                            fii = fii,
                            dii = dii,
                            ndsId = ndsId,
                            xbrlUrl = xbrlUrl
                        )
                    )
                }
            }
            return entries.sortedByDescending { it.epoch }
        }

        internal fun resolveNonInstitutionalPublic(
            promoterPct: Double?,
            sebiTotalPublicPct: Double?,
            fiiPct: Double?,
            diiPct: Double?,
            directNonInstPct: Double?
        ): Double? {
            val instTotal = (fiiPct ?: 0.0) + (diiPct ?: 0.0)
            val hasInstSplit = fiiPct != null || diiPct != null

            if (directNonInstPct != null && directNonInstPct.isFinite()) {
                // Guard against accidentally capturing SEBI total public instead of non-institutional public
                if (sebiTotalPublicPct != null &&
                    hasInstSplit &&
                    instTotal > 0.5 &&
                    abs(directNonInstPct - sebiTotalPublicPct) < 0.25
                ) {
                    return (sebiTotalPublicPct - instTotal).coerceIn(0.0, 100.0)
                }
                return directNonInstPct.coerceIn(0.0, 100.0)
            }

            if (sebiTotalPublicPct != null && hasInstSplit) {
                val promo = promoterPct ?: 0.0
                val looksLikeCombinedSebiPublic =
                    abs((promo + sebiTotalPublicPct) - 100.0) <= 5.0 ||
                        (promo + sebiTotalPublicPct + instTotal) > 101.5
                return if (looksLikeCombinedSebiPublic) {
                    (sebiTotalPublicPct - instTotal).coerceIn(0.0, 100.0)
                } else {
                    sebiTotalPublicPct.coerceIn(0.0, 100.0)
                }
            }

            if (promoterPct != null && fiiPct != null && diiPct != null) {
                return (100.0 - promoterPct - fiiPct - diiPct).coerceIn(0.0, 100.0)
            }

            // Do not misreport SEBI combined public (which includes FII + DII) as retail-only Public
            return null
        }

        internal fun buildShareholdingDataFromMasterAndSplits(
            latest: NseQuarterMasterRecord,
            prev: NseQuarterMasterRecord?,
            latestSplit: ShareholdingQuarterSplit? = null,
            prevSplit: ShareholdingQuarterSplit? = null
        ): ShareholdingPatternData {
            val latestPromoter = latest.promoter ?: latestSplit?.promoterPct
            val prevPromoter = prev?.promoter ?: prevSplit?.promoterPct

            val latestFii = latestSplit?.fiiPct ?: latest.fii
            val prevFii = prevSplit?.fiiPct ?: prev?.fii

            val latestDii = latestSplit?.diiPct ?: latest.dii
            val prevDii = prevSplit?.diiPct ?: prev?.dii

            val latestPublic = resolveNonInstitutionalPublic(
                promoterPct = latestPromoter,
                sebiTotalPublicPct = latest.sebiTotalPublic,
                fiiPct = latestFii,
                diiPct = latestDii,
                directNonInstPct = latestSplit?.nonInstPublicPct
            )
            val prevPublic = if (prev != null) {
                resolveNonInstitutionalPublic(
                    promoterPct = prevPromoter,
                    sebiTotalPublicPct = prev.sebiTotalPublic,
                    fiiPct = prevFii,
                    diiPct = prevDii,
                    directNonInstPct = prevSplit?.nonInstPublicPct
                )
            } else {
                null
            }

            val hasInstSplit = latestFii != null || latestDii != null
            val sourceLabel = if (hasInstSplit) {
                "NSE India Shareholding"
            } else {
                "NSE India Shareholding (FII/DII split unavailable)"
            }

            val rows = listOf(
                FinancialAnalysisCalculator.buildShareholdingRow("Promoter", latestPromoter, prevPromoter),
                FinancialAnalysisCalculator.buildShareholdingRow("FII", latestFii, prevFii),
                FinancialAnalysisCalculator.buildShareholdingRow("DII", latestDii, prevDii),
                FinancialAnalysisCalculator.buildShareholdingRow("Public", latestPublic, prevPublic)
            )

            return ShareholdingPatternData(
                latestQuarterLabel = latest.label,
                previousQuarterLabel = prev?.label,
                sourceLabel = sourceLabel,
                rows = rows
            )
        }

        internal fun parseNseShareholdingMasterJson(jsonText: String): ShareholdingPatternData? {
            val records = parseNseShareholdingMasterRecords(jsonText)
            if (records.isEmpty()) return null
            return buildShareholdingDataFromMasterAndSplits(
                latest = records.first(),
                prev = records.getOrNull(1)
            )
        }

        /**
         * Parses official SEBI/NSE XBRL shareholding pattern XML (`in-bse-shp` / `in-capmkt` taxonomy).
         * Extracts Promoter, FII (Institutions Foreign), DII (Institutions Domestic), and
         * Non-Institutional Public percentages without double-counting child sub-categories.
         */
        internal fun parseNseShareholdingXbrlXml(xmlText: String): ShareholdingQuarterSplit? {
            if (xmlText.isBlank()) return null
            val contextMembers = HashMap<String, MutableList<String>>()
            val primaryPctByContext = LinkedHashMap<String, Double>()
            val fallbackPctByContext = LinkedHashMap<String, Double>()

            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xmlText))

            var currentContextId: String? = null
            var inExplicitMember = false
            var currentFactTag: String? = null
            var currentFactContextRef: String? = null
            val textBuf = StringBuilder()

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val localName = parser.name.substringAfter(':')
                        when {
                            localName.equals("context", ignoreCase = true) -> {
                                currentContextId = parser.getAttributeValue(null, "id")?.trim()
                            }
                            localName.equals("explicitMember", ignoreCase = true) && currentContextId != null -> {
                                inExplicitMember = true
                                textBuf.setLength(0)
                            }
                            localName.equals("ShareholdingAsAPercentageOfTotalNumberOfShares", ignoreCase = true) ||
                                localName.equals("ShareholdingAsAPercentageOfTotalNumberOfSharesCalculatedAsPerSCRR1957", ignoreCase = true) ||
                                localName.equals("PercentageOfTotalNumberOfShares", ignoreCase = true) -> {
                                currentFactTag = localName
                                currentFactContextRef = parser.getAttributeValue(null, "contextRef")?.trim()
                                textBuf.setLength(0)
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inExplicitMember || currentFactTag != null) {
                            textBuf.append(parser.text)
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val localName = parser.name.substringAfter(':')
                        when {
                            localName.equals("context", ignoreCase = true) -> {
                                currentContextId = null
                            }
                            localName.equals("explicitMember", ignoreCase = true) && inExplicitMember -> {
                                val memberLocal = textBuf.toString().trim().substringAfter(':')
                                val ctxId = currentContextId
                                if (ctxId != null && memberLocal.isNotBlank()) {
                                    contextMembers.getOrPut(ctxId) { mutableListOf() }.add(memberLocal)
                                }
                                inExplicitMember = false
                            }
                            currentFactTag != null && localName.equals(currentFactTag, ignoreCase = true) -> {
                                val ctxRef = currentFactContextRef
                                val num = textBuf.toString().trim().removeSuffix("%").toDoubleOrNull()
                                if (ctxRef != null && num != null && num.isFinite() && num >= 0.0) {
                                    if (localName.equals("ShareholdingAsAPercentageOfTotalNumberOfShares", ignoreCase = true)) {
                                        primaryPctByContext[ctxRef] = num
                                    } else {
                                        fallbackPctByContext[ctxRef] = num
                                    }
                                }
                                currentFactTag = null
                                currentFactContextRef = null
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            val pctByContext = if (primaryPctByContext.isNotEmpty()) primaryPctByContext else fallbackPctByContext
            if (pctByContext.isEmpty()) return null

            fun normalizeMemberKey(raw: String): String =
                raw.trim()
                    .replace(Regex("Member$", RegexOption.IGNORE_CASE), "")
                    .lowercase(Locale.US)
                    .replace(Regex("[^a-z0-9]"), "")

            fun normalizeContextIdKey(raw: String): String =
                raw.trim()
                    .replace(Regex("(?<=[a-z])I$"), "")
                    .replace(Regex("(?<=[a-z])D$"), "")
                    .replace(Regex("Member$", RegexOption.IGNORE_CASE), "")
                    .lowercase(Locale.US)
                    .replace(Regex("[^a-z0-9]"), "")

            var promoterTotal: Double? = null
            var publicTotal: Double? = null
            var diiSummary: Double? = null
            var fiiSummary: Double? = null
            var nonInstSummary: Double? = null
            var publicGovtSummary: Double? = null

            var diiLeafSum = 0.0
            var hasDiiLeaf = false
            var fiiLeafSum = 0.0
            var hasFiiLeaf = false
            var fpiSubtotal: Double? = null

            for ((ctxRef, rawVal) in pctByContext) {
                val members = contextMembers[ctxRef].orEmpty()
                val keys = buildList {
                    members.forEach { add(normalizeMemberKey(it)) }
                    add(normalizeContextIdKey(ctxRef))
                }.distinct()

                // Skip multi-dimensional shareholder-name rows (which belong to individual entity tables)
                if (members.size > 1) continue

                val key = keys.firstOrNull().orEmpty()
                when {
                    key == "shareholdingofpromoterandpromotergroup" ||
                        key == "promoterandpromotergroup" ||
                        key == "promotersandpromotergroup" -> {
                        if (promoterTotal == null) promoterTotal = rawVal
                    }
                    key == "publicshareholding" ||
                        key == "shareholdingofpublicshareholder" ||
                        key == "public" -> {
                        if (publicTotal == null) publicTotal = rawVal
                    }
                    key == "institutionsdomestic" ||
                        key == "domesticinstitutionalinvestors" ||
                        key == "domesticinstitutions" -> {
                        diiSummary = rawVal
                    }
                    key == "institutionsforeign" ||
                        key == "foreigninstitutions" -> {
                        fiiSummary = rawVal
                    }
                    key == "noninstitutions" ||
                        key == "noninstitutionalinvestors" -> {
                        nonInstSummary = rawVal
                    }
                    key.startsWith("centralgovernmentorstategovernment") ||
                        key == "centralgovernmentandstategovernments" -> {
                        if (!ctxRef.contains("promoter", ignoreCase = true)) {
                            publicGovtSummary = (publicGovtSummary ?: 0.0) + rawVal
                        }
                    }
                    key == "foreignportfolioinvestors" -> {
                        fpiSubtotal = rawVal
                    }
                    key == "foreignportfolioinvestorscategoryone" ||
                        key == "foreignportfolioinvestorscategorytwo" ||
                        key == "foreignportfolioinvestorscategoryi" ||
                        key == "foreignportfolioinvestorscategoryii" ||
                        key == "foreigninstitutionalinvestors" ||
                        key == "foreignventurecapitalinvestors" ||
                        key == "foreignbanks" ||
                        key == "sovereignwealthfundsforeign" -> {
                        fiiLeafSum += rawVal
                        hasFiiLeaf = true
                    }
                    key == "mutualfundsoruti" ||
                        key == "mutualfunds" ||
                        key == "venturecapitalfunds" ||
                        key == "alternateinvestmentfunds" ||
                        key == "banks" ||
                        key == "financialinstitutionsorbanks" ||
                        key == "financialinstitutions" ||
                        key == "insurancecompanies" ||
                        key == "providentfundsorpensionfunds" ||
                        key == "assetreconstructioncompanies" ||
                        key == "nbfcsregisteredwithrbi" ||
                        key == "sovereignwealthfundsdomestic" ||
                        key == "otherfinancialinstitutions" -> {
                        diiLeafSum += rawVal
                        hasDiiLeaf = true
                    }
                }
            }

            val rawDii = diiSummary ?: if (hasDiiLeaf) diiLeafSum else null
            val rawFii = fiiSummary ?: fpiSubtotal ?: if (hasFiiLeaf) fiiLeafSum else null
            val rawNonInst = when {
                nonInstSummary != null -> nonInstSummary + (publicGovtSummary ?: 0.0)
                else -> null
            }

            if (rawDii == null && rawFii == null && rawNonInst == null && promoterTotal == null) {
                return null
            }

            // SEBI XBRL files often store percentages as decimal fractions (e.g. 0.1792 for 17.92%)
            val coreVals = listOfNotNull(promoterTotal, publicTotal, rawDii, rawFii, rawNonInst)
            val maxVal = coreVals.maxOrNull() ?: 0.0
            val sumCheck = (promoterTotal ?: 0.0) + (publicTotal ?: ((rawDii ?: 0.0) + (rawFii ?: 0.0) + (rawNonInst ?: 0.0)))
            val scale = if (maxVal <= 1.0 && sumCheck in 0.5..1.05) 100.0 else 1.0

            fun scaled(v: Double?): Double? = v?.let { (it * scale).coerceIn(0.0, 100.0) }

            return ShareholdingQuarterSplit(
                promoterPct = scaled(promoterTotal),
                fiiPct = scaled(rawFii),
                diiPct = scaled(rawDii),
                nonInstPublicPct = scaled(rawNonInst)
            )
        }

        internal fun parseNseInstitutionSplitJson(jsonText: String): ShareholdingQuarterSplit? {
            val root = runCatching { JSONTokener(jsonText).nextValue() }.getOrNull() ?: return null
            val allObjects = mutableListOf<JSONObject>()
            fun collect(node: Any?) {
                when (node) {
                    is JSONObject -> {
                        allObjects.add(node)
                        val keys = node.keys()
                        while (keys.hasNext()) collect(node.opt(keys.next()))
                    }
                    is JSONArray -> {
                        for (i in 0 until node.length()) collect(node.opt(i))
                    }
                }
            }
            collect(root)

            var promoterSummary: Double? = null
            var diiSummary: Double? = null
            var fiiSummary: Double? = null
            var nonInstSummary: Double? = null
            var publicGovt: Double? = null

            var fiiLeafSum = 0.0
            var hasFiiLeaf = false
            var diiLeafSum = 0.0
            var hasDiiLeaf = false

            for (obj in allObjects) {
                val catRaw = listOf("category", "COL_I", "col1", "particulars", "desc", "shareholderCategory")
                    .firstNotNullOfOrNull { k -> obj.optString(k, "").trim().takeIf { it.isNotEmpty() } }
                    ?: continue
                val cat = catRaw.lowercase(Locale.US)
                val pct = listOf("shareholding", "COL_VII", "col7", "shareholdingPct", "percentage", "perOfTotalShares")
                    .firstNotNullOfOrNull { k ->
                        if (!obj.has(k) || obj.isNull(k)) null
                        else when (val raw = obj.get(k)) {
                            is Number -> raw.toDouble().takeIf { it.isFinite() }
                            is String -> raw.trim().removeSuffix("%").toDoubleOrNull()?.takeIf { it.isFinite() }
                            else -> null
                        }
                    } ?: continue
                if (pct !in 0.0..100.0) continue

                val isSummaryRow = cat.contains("sub-total") || cat.contains("subtotal") ||
                    cat.startsWith("total ") || cat == "institutions (domestic)" ||
                    cat == "institutions (foreign)" || cat == "non-institutions"

                when {
                    cat.contains("total shareholding of promoter") || cat == "promoter & promoter group" -> {
                        if (promoterSummary == null) promoterSummary = pct
                    }
                    cat.contains("sub-total (b)(1)") ||
                        cat == "institutions (domestic)" ||
                        cat.contains("total domestic institution") -> {
                        if (diiSummary == null || pct > diiSummary!!) {
                            diiSummary = pct
                        }
                    }
                    cat.contains("sub-total (b)(2)") ||
                        cat == "institutions (foreign)" ||
                        cat.contains("total foreign institution") -> {
                        if (fiiSummary == null || pct > fiiSummary!!) {
                            fiiSummary = pct
                        }
                    }
                    cat.contains("sub-total (b)(4)") ||
                        cat == "non-institutions" ||
                        cat.contains("total non-institutions") -> {
                        if (nonInstSummary == null || pct > nonInstSummary!!) {
                            nonInstSummary = pct
                        }
                    }
                    (cat.contains("central government") || cat.contains("state government")) &&
                        !cat.contains("promoter") && !isSummaryRow -> {
                        publicGovt = (publicGovt ?: 0.0) + pct
                    }
                    !isSummaryRow && (cat.contains("foreign portfolio") || cat.contains("fii") || cat.contains("fpi")) -> {
                        fiiLeafSum += pct; hasFiiLeaf = true
                    }
                    !isSummaryRow && (
                        cat.contains("mutual fund") || cat.contains("financial institution") ||
                            cat.contains("insurance") || cat.contains("banks") ||
                            cat.contains("alternate investment") || cat.contains("provident fund") ||
                            cat.contains("nbfc")
                        ) -> {
                        diiLeafSum += pct; hasDiiLeaf = true
                    }
                }
            }

            val finalFii = fiiSummary ?: if (hasFiiLeaf) fiiLeafSum.coerceAtMost(100.0) else null
            val finalDii = diiSummary ?: if (hasDiiLeaf) diiLeafSum.coerceAtMost(100.0) else null
            val finalNonInst = nonInstSummary?.let { (it + (publicGovt ?: 0.0)).coerceAtMost(100.0) }

            if (finalFii == null && finalDii == null && finalNonInst == null) return null
            return ShareholdingQuarterSplit(
                promoterPct = promoterSummary,
                fiiPct = finalFii,
                diiPct = finalDii,
                nonInstPublicPct = finalNonInst
            )
        }

        private fun parseIsoDateEpochSec(raw: String): Long? {
            if (raw.isBlank()) return null
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return runCatching { sdf.parse(raw.trim())?.time?.div(1000L) }.getOrNull()
        }

        internal fun parseNseAnnouncementsJson(
            jsonText: String,
            ticker: String = ""
        ): List<CorporateAnnouncement> {
            val arr = runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyList()
            val items = mutableListOf<CorporateAnnouncement>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val desc = obj.optString("desc", "").trim()
                val attchmntText = obj.optString("attchmntText", "").trim()
                val title = when {
                    desc.isNotBlank() && attchmntText.isNotBlank() && !attchmntText.equals(desc, ignoreCase = true) ->
                        "$desc — ${attchmntText.take(150)}"
                    attchmntText.isNotBlank() -> attchmntText.take(180)
                    desc.isNotBlank() -> desc.take(180)
                    else -> continue
                }
                val dateText = obj.optString("an_dt", obj.optString("exchdisstime", "")).trim()
                val rawFile = obj.optString("attchmntFile", "").trim()
                val attachmentUrl = when {
                    rawFile.isBlank() || rawFile.equals("null", ignoreCase = true) || rawFile == "-" -> {
                        if (ticker.isNotBlank()) {
                            "https://www.nseindia.com/get-quotes/equity?symbol=${URLEncoder.encode(ticker, "UTF-8")}"
                        } else ""
                    }
                    rawFile.startsWith("https://", ignoreCase = true) || rawFile.startsWith("http://", ignoreCase = true) -> rawFile
                    rawFile.startsWith("//") -> "https:$rawFile"
                    rawFile.startsWith("/") -> "https://nsearchives.nseindia.com$rawFile"
                    else -> "https://nsearchives.nseindia.com/$rawFile"
                }
                val publishedAtSec = parseNseAnnouncementTimestampSec(dateText) ?: 0L
                items.add(
                    CorporateAnnouncement(
                        title = title,
                        category = desc,
                        dateText = dateText,
                        exchange = "NSE",
                        attachmentUrl = attachmentUrl,
                        publishedAtSec = publishedAtSec
                    )
                )
                if (items.size >= 12) break
            }
            return items
        }

        private fun normalizeExternalUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            return when {
                trimmed.startsWith("https://", ignoreCase = true) ||
                    trimmed.startsWith("http://", ignoreCase = true) -> trimmed
                trimmed.startsWith("//") -> "https:$trimmed"
                else -> ""
            }
        }

        private fun extractCompanyMatchTokens(companyName: String?): List<String> {
            if (companyName.isNullOrBlank()) return emptyList()
            val stopWords = setOf(
                "limited", "ltd", "india", "indian", "industries", "industry",
                "private", "pvt", "company", "corp", "corporation", "enterprises",
                "enterprise", "holdings", "holding", "group", "international",
                "services", "solutions", "technologies", "technology", "mills", "the", "and", "of"
            )
            return companyName
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.length >= 3 && it !in stopWords }
                .distinct()
        }

        private fun isTextRelevantToStock(
            text: String,
            ticker: String,
            companyTokens: List<String>
        ): Boolean {
            if (text.isBlank()) return false
            val lower = text.lowercase(Locale.US)
            val tickerLower = ticker.lowercase(Locale.US)
            if (tickerLower.length >= 3 && Regex("\\b${Regex.escape(tickerLower)}\\b").containsMatchIn(lower)) {
                return true
            }
            if (companyTokens.isEmpty()) return false
            val firstToken = companyTokens.first()
            if (companyTokens.size == 1) {
                return firstToken.length >= 4 && lower.contains(firstToken)
            }
            val matchCount = companyTokens.count { tok -> lower.contains(tok) }
            return matchCount >= 2 || (firstToken.length >= 5 && lower.contains(firstToken))
        }

        private fun isOfficialFilingHeadline(
            title: String,
            publisher: String,
            link: String
        ): Boolean {
            val lowerTitle = title.lowercase(Locale.US)
            val lowerPub = publisher.lowercase(Locale.US)
            val lowerLink = link.lowercase(Locale.US)
            if (lowerLink.contains("nseindia.com") || lowerPub.contains("nse")) return true
            val filingKeywords = listOf(
                "board meeting", "outcome of board", "exchange filing", "nse filing", "bse filing",
                "regulation 30", "allotment", "shareholding pattern", "trading window",
                "intimation", "corporate announcement", "agm", "egm", "postal ballot",
                "dividend", "quarterly results", "financial results", "credit rating",
                "letter of award", "work order", "order win", "bags order"
            )
            return filingKeywords.any { lowerTitle.contains(it) }
        }

        private fun inferFilingCategory(title: String): String {
            val lower = title.lowercase(Locale.US)
            return when {
                lower.contains("board meeting") || lower.contains("outcome of board") -> "Board Meeting"
                lower.contains("result") || lower.contains("earnings") || lower.contains("q1") ||
                    lower.contains("q2") || lower.contains("q3") || lower.contains("q4") -> "Quarterly Results"
                lower.contains("dividend") || lower.contains("buyback") || lower.contains("bonus") -> "Dividend / Payout"
                lower.contains("order") || lower.contains("contract") || lower.contains("letter of award") -> "Order / Contract"
                lower.contains("allotment") || lower.contains("preferential") || lower.contains("qip") -> "Allotment"
                lower.contains("shareholding") || lower.contains("insider") || lower.contains("sast") -> "Shareholding"
                lower.contains("credit rating") -> "Credit Rating"
                lower.contains("regulation 30") || lower.contains("clarification") || lower.contains("sebi") -> "Regulatory Filing"
                else -> "NSE Filing"
            }
        }

        private fun parseRssDateEpochSec(raw: String): Long? {
            if (raw.isBlank()) return null
            val patterns = listOf(
                "EEE, dd MMM yyyy HH:mm:ss zzz",
                "EEE, dd MMM yyyy HH:mm:ss Z",
                "dd MMM yyyy HH:mm:ss zzz",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
            )
            for (pattern in patterns) {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                val parsed = runCatching { sdf.parse(raw)?.time?.div(1000L) }.getOrNull()
                if (parsed != null) return parsed
            }
            return null
        }

        private fun parseNseAnnouncementTimestampSec(raw: String): Long? {
            if (raw.isBlank()) return null
            val ist = TimeZone.getTimeZone("Asia/Kolkata")
            val patterns = listOf(
                "dd-MMM-yyyy HH:mm:ss",
                "dd-MMM-yyyy HH:mm",
                "dd-MM-yyyy HH:mm:ss",
                "yyyy-MM-dd HH:mm:ss",
                "dd-MMM-yyyy",
                "dd-MM-yyyy",
                "yyyy-MM-dd"
            )
            for (pattern in patterns) {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = ist
                }
                val parsed = runCatching { sdf.parse(raw.trim())?.time?.div(1000L) }.getOrNull()
                if (parsed != null) return parsed
            }
            return null
        }

        private fun parseNseDateEpochSec(raw: String): Long? {
            if (raw.isBlank()) return null
            for (pattern in listOf("dd-MMM-yyyy", "dd-MM-yyyy", "yyyy-MM-dd")) {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = runCatching { sdf.parse(raw.trim())?.time?.div(1000L) }.getOrNull()
                if (parsed != null) return parsed
            }
            return null
        }
    }
}
