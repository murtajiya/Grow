package com.example.data.repository

import android.util.Log
import com.example.data.local.OfflineCacheDao
import com.example.data.local.QualityFundamentalStock
import com.example.data.local.QualityFundamentalStockDao
import com.example.data.local.StockSnapshotDao
import com.example.data.remote.DataFreshnessPolicy
import com.example.data.remote.NetworkModule
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.pow

/**
 * Lightweight primary + fallback backfill engine for `3Y%` (`return3Y` / `perf3yPct`) and locally
 * derived `3Y CAGR` (`cagr3Y`).
 *
 * Priority order (never overwrites a valid non-null value with `null`):
 * 1. Primary (TradingView Scanner): existing non-null `Perf.3Y` already stored on Room / live model.
 * 2. Local Candle Derivation (0 network bytes): derives from already-cached daily/weekly/monthly candles.
 * 3. Yahoo Finance Lightweight Chart Fallback: `v8/finance/chart/{SYMBOL}.NS?range=5y&interval=1mo`
 *    (~60 monthly closes). Picks the close closest to 36 months ago (±75 days).
 * 4. Optional Backup (Screener.in): parses `Stock Price CAGR` `3 Years` row if Yahoo returns `null`.
 *
 * Guarantees:
 * - Bulk network backfill runs ONLY off-market hours (`!MarketHoursUtil.isIndianMarketOpen`).
 * - Shares OkHttp disk cache via [NetworkModule.newSharedClientBuilder].
 * - Enforces 7-day populated TTL & 24h retry TTL so requests stay rare and lightweight.
 * - Never alters `RS` (Return Score) — `3Y%` and `3Y CAGR` are display-only.
 */
object Return3YBackfillEngine {

    private const val TAG = "Return3YBackfillEngine"
    private const val POPULATED_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val RETRY_TTL_MS = DataFreshnessPolicy.TIER_4_QUARTERLY_TTL_MS
    private const val MAX_NETWORK_SYMBOLS_PER_RUN = 150
    private const val BATCH_SIZE = 12
    private const val BATCH_DELAY_MS = 120L
    private const val DAYS_3Y_SECONDS = 36L * 30.4375 * 86_400.0
    private const val TOLERANCE_SECONDS = 75L * 86_400L
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val runMutex = Mutex()
    private val networkSemaphore = Semaphore(3)
    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }
    private val singleSymbolAttemptCache = ConcurrentHashMap<String, Long>()

    private val screenerCagrRegex = Regex(
        """Stock Price CAGR[\s\S]{0,600}?3 Years\s*[:\s]*</td>\s*<td[^>]*>\s*([+-]?\d+(?:\.\d+)?)\s*%""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val screenerCagrFallbackRegex = Regex(
        """3\s*Years?\s*:\s*([+-]?\d+(?:\.\d+)?)\s*%""",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val httpClient: OkHttpClient by lazy {
        NetworkModule.newSharedClientBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    data class Return3YResult(
        val perf3Y: Double,
        val cagr3Y: Double?
    )

    /**
     * Computes `3Y CAGR` locally from total `3Y%` return:
     * `((1 + perf3Y / 100)^(1/3) - 1) * 100`, only when `1 + perf3Y / 100 > 0`.
     */
    fun computeCagr3Y(perf3Y: Double?): Double? {
        val valid = perf3Y?.takeIf { it.isFinite() } ?: return null
        val factor = 1.0 + valid / 100.0
        if (factor <= 0.0) return null
        return ((factor.pow(1.0 / 3.0)) - 1.0) * 100.0
    }

    /**
     * Derives total `3Y%` return from a timestamped close series (daily, weekly, or monthly).
     * Requires history reaching back to at least `(latestTs - 36 months + 75 days)` so newer IPOs
     * safely stay `null`.
     */
    internal fun computeReturn3YFromSeries(
        timestampsSec: List<Long>,
        closes: List<Double?>,
        liveLtp: Double = 0.0
    ): Return3YResult? {
        val count = minOf(timestampsSec.size, closes.size)
        if (count < 2) return null

        val points = ArrayList<Pair<Long, Double>>(count)
        for (i in 0 until count) {
            val ts = timestampsSec[i]
            val close = closes[i] ?: continue
            if (ts > 0L && close.isFinite() && close > 0.0) {
                points.add(ts to close)
            }
        }
        if (points.size < 2) return null
        points.sortBy { it.first }

        val latestPoint = points.last()
        val earliestTs = points.first().first
        val targetTs = latestPoint.first - DAYS_3Y_SECONDS.toLong()
        if (earliestTs > targetTs + TOLERANCE_SECONDS) {
            // Listed less than ~3 years ago — keep null so IPOs are never misrepresented.
            return null
        }

        var bestClose = 0.0
        var bestDiff = Long.MAX_VALUE
        for ((ts, close) in points) {
            val diff = abs(ts - targetTs)
            if (diff < bestDiff) {
                bestDiff = diff
                bestClose = close
            }
        }
        if (bestClose <= 0.0 || bestDiff > TOLERANCE_SECONDS) return null

        val currentRef = if (liveLtp.isFinite() && liveLtp > 0.0) liveLtp else latestPoint.second
        val perf3Y = ((currentRef - bestClose) / bestClose) * 100.0
        if (!perf3Y.isFinite()) return null
        return Return3YResult(
            perf3Y = perf3Y,
            cagr3Y = computeCagr3Y(perf3Y)
        )
    }

    internal fun computeReturn3YFromCandles(
        candles: List<OhlcCandle>,
        liveLtp: Double = 0.0
    ): Return3YResult? {
        if (candles.size < 2) return null
        val timestamps = ArrayList<Long>(candles.size)
        val closes = ArrayList<Double?>(candles.size)
        for (c in candles) {
            timestamps.add(c.timestampSec)
            closes.add(c.close)
        }
        return computeReturn3YFromSeries(timestamps, closes, liveLtp)
    }

    private fun needsNetworkBackfill(
        row: QualityFundamentalStock,
        nowMillis: Long
    ): Boolean {
        val lastAt = row.perf3YBackfilledAtMillis
        if (row.return3Y == null || !row.return3Y.isFinite()) {
            if (lastAt <= 0L) return true
            return (nowMillis - lastAt) >= RETRY_TTL_MS
        }
        // Already populated — only refresh after weekly TTL if missing cagr3Y
        if (row.cagr3Y == null && computeCagr3Y(row.return3Y) != null) {
            return false // Local derivation handles cagr3Y with 0 network bytes
        }
        return (nowMillis - lastAt) >= POPULATED_TTL_MS
    }

    /**
     * Bulk silent backfill for `ACTIVE` [QualityFundamentalStock] rows missing `return3Y`
     * (plus zero-byte local derivation for `cagr3Y` and cached candles).
     *
     * @return Number of Room rows updated.
     */
    suspend fun backfillMissingReturn3Y(
        dao: QualityFundamentalStockDao,
        snapshotDao: StockSnapshotDao? = null,
        offlineCacheDao: OfflineCacheDao? = null,
        liveStocks: List<IntradayStock> = emptyList(),
        allowNetwork: Boolean = true,
        nowMillis: Long = System.currentTimeMillis(),
        onPersistedSnapshotPerf3Y: ((symbol: String, perf3Y: Double) -> Unit)? = null
    ): Int = withContext(Dispatchers.IO) {
        if (!runMutex.tryLock()) return@withContext 0
        try {
            val activeRows = runCatching { dao.getActive() }.getOrDefault(emptyList())
            if (activeRows.isEmpty()) return@withContext 0

            val isMarketOpen = MarketHoursUtil.isIndianMarketOpen(nowMillis)
            val canUseNetwork = allowNetwork && !isMarketOpen

            val liveBySymbol = HashMap<String, IntradayStock>(liveStocks.size * 2)
            for (s in liveStocks) {
                liveBySymbol[MasterQualityRepository.normalizeSymbol(s.metadata.symbol)] = s
            }

            val workingRows = LinkedHashMap<String, QualityFundamentalStock>(activeRows.size)
            val dirtySymbols = LinkedHashSet<String>()
            val publishedUpdates = LinkedHashMap<String, Double>()
            val networkCandidates = ArrayList<QualityFundamentalStock>()

            for (row in activeRows) {
                val norm = MasterQualityRepository.normalizeSymbol(row.symbol)
                val live = liveBySymbol[norm]
                val liveLtp = live?.lastPrice ?: 0.0
                var updated = row

                // Tier 1: Keep existing TradingView / live non-null return3Y (never overwrite with null)
                val existingValid = row.return3Y?.takeIf { it.isFinite() }
                    ?: live?.returnSummary?.return3Y?.takeIf { it.isFinite() }
                if (existingValid != null && updated.return3Y == null) {
                    updated = updated.copy(
                        return3Y = existingValid,
                        cagr3Y = computeCagr3Y(existingValid),
                        perf3YBackfilledAtMillis = nowMillis
                    )
                    dirtySymbols.add(norm)
                    publishedUpdates[updated.symbol] = existingValid
                } else if (existingValid != null && updated.cagr3Y == null) {
                    val cagr = computeCagr3Y(existingValid)
                    if (cagr != null) {
                        updated = updated.copy(cagr3Y = cagr)
                        dirtySymbols.add(norm)
                    }
                }

                // Tier 2: Local cached candle derivation (0 network bytes)
                if (updated.return3Y == null || !updated.return3Y.isFinite()) {
                    val fromLiveCandles = live?.candles?.takeIf { it.size >= 2 }?.let {
                        computeReturn3YFromCandles(it, liveLtp)
                    }
                    val fromCacheCandles = if (fromLiveCandles == null && offlineCacheDao != null) {
                        tryDeriveFromCachedCandles(offlineCacheDao, updated.symbol, liveLtp)
                    } else {
                        null
                    }
                    val derived = fromLiveCandles ?: fromCacheCandles
                    if (derived != null) {
                        updated = updated.copy(
                            return3Y = derived.perf3Y,
                            cagr3Y = derived.cagr3Y,
                            perf3YBackfilledAtMillis = nowMillis
                        )
                        dirtySymbols.add(norm)
                        publishedUpdates[updated.symbol] = derived.perf3Y
                    }
                }

                workingRows[norm] = updated

                if (canUseNetwork && updated.return3Y == null && needsNetworkBackfill(updated, nowMillis)) {
                    networkCandidates.add(updated)
                }
            }

            // Tier 3 (Yahoo 5y/1mo) + Tier 4 (Screener.in CAGR HTML backup) — off-market only
            if (canUseNetwork && networkCandidates.isNotEmpty()) {
                val batchPool = networkCandidates.take(MAX_NETWORK_SYMBOLS_PER_RUN)
                val batches = batchPool.chunked(BATCH_SIZE)
                for ((batchIndex, batch) in batches.withIndex()) {
                    val results = coroutineScope {
                        batch.map { row ->
                            async(Dispatchers.IO) {
                                val norm = MasterQualityRepository.normalizeSymbol(row.symbol)
                                val ltp = liveBySymbol[norm]?.lastPrice ?: 0.0
                                val res = networkSemaphore.withPermit {
                                    fetchYahooReturn3Y(row.symbol, ltp)
                                        ?: fetchScreenerReturn3Y(row.ticker.ifBlank { row.symbol.substringBefore('.') })
                                }
                                Triple(norm, row, res)
                            }
                        }.awaitAll()
                    }
                    for ((norm, row, res) in results) {
                        val current = workingRows[norm] ?: row
                        val next = if (res != null && current.return3Y == null) {
                            publishedUpdates[current.symbol] = res.perf3Y
                            current.copy(
                                return3Y = res.perf3Y,
                                cagr3Y = res.cagr3Y,
                                perf3YBackfilledAtMillis = nowMillis
                            )
                        } else {
                            // Stamp attempt timestamp so we respect the 24h retry TTL (IPOs / failures).
                            current.copy(perf3YBackfilledAtMillis = nowMillis)
                        }
                        workingRows[norm] = next
                        dirtySymbols.add(norm)
                    }
                    if (batchIndex < batches.lastIndex) {
                        delay(BATCH_DELAY_MS)
                    }
                }
            }

            if (dirtySymbols.isEmpty()) return@withContext 0

            val toPersist = dirtySymbols.mapNotNull { workingRows[it] }
            toPersist.chunked(200).forEach { chunk ->
                runCatching { dao.upsertAll(chunk) }
            }

            if (snapshotDao != null && publishedUpdates.isNotEmpty()) {
                for ((sym, perf3Y) in publishedUpdates) {
                    runCatching { snapshotDao.updatePerf3y(sym, perf3Y) }
                    onPersistedSnapshotPerf3Y?.invoke(sym, perf3Y)
                }
            } else if (onPersistedSnapshotPerf3Y != null && publishedUpdates.isNotEmpty()) {
                for ((sym, perf3Y) in publishedUpdates) {
                    onPersistedSnapshotPerf3Y(sym, perf3Y)
                }
            }

            if (publishedUpdates.isNotEmpty()) {
                UnifiedScoreEngine.publishReturn3YUpdates(publishedUpdates)
            }

            Log.d(
                TAG,
                "Backfilled 3Y%: updated=${toPersist.size}, newlyPopulated=${publishedUpdates.size}, marketOpen=$isMarketOpen"
            )
            toPersist.size
        } finally {
            runMutex.unlock()
        }
    }

    /**
     * One-shot single-symbol fetch when the user opens Stock Detail for a stock whose `return3Y`
     * is currently `null` (TTL-gated per symbol, zero polling). Works for both Master Quality and
     * Portfolio/Watchlist symbols.
     */
    suspend fun backfillSingleSymbol(
        symbol: String,
        liveLtp: Double,
        localCandles: List<OhlcCandle> = emptyList(),
        dao: QualityFundamentalStockDao? = null,
        snapshotDao: StockSnapshotDao? = null,
        offlineCacheDao: OfflineCacheDao? = null,
        nowMillis: Long = System.currentTimeMillis(),
        onPersistedSnapshotPerf3Y: ((symbol: String, perf3Y: Double) -> Unit)? = null
    ): Return3YResult? = withContext(Dispatchers.IO) {
        val norm = MasterQualityRepository.normalizeSymbol(symbol)
        if (norm.isEmpty()) return@withContext null

        val lastAttempt = singleSymbolAttemptCache[norm] ?: 0L
        if (lastAttempt > 0L && (nowMillis - lastAttempt) < RETRY_TTL_MS) {
            return@withContext null
        }

        // Check cached Quality row first so we never re-fetch a populated symbol.
        val existingRow = runCatching { dao?.getBySymbols(listOf(norm))?.firstOrNull() }.getOrNull()
        val existingVal = existingRow?.return3Y?.takeIf { it.isFinite() }
        if (existingVal != null) {
            val res = Return3YResult(existingVal, existingRow.cagr3Y ?: computeCagr3Y(existingVal))
            UnifiedScoreEngine.publishReturn3YUpdates(mapOf(norm to res.perf3Y))
            return@withContext res
        }

        // Check local candles first (0 network bytes)
        var resolved: Return3YResult? = if (localCandles.size >= 2) {
            computeReturn3YFromCandles(localCandles, liveLtp)
        } else null
        if (resolved == null && offlineCacheDao != null) {
            resolved = tryDeriveFromCachedCandles(offlineCacheDao, norm, liveLtp)
        }

        // Fallback to Yahoo 5y/1mo -> Screener.in HTML backup
        if (resolved == null) {
            val rowBackfillAt = existingRow?.perf3YBackfilledAtMillis ?: 0L
            val rowTtlOk = rowBackfillAt <= 0L || (nowMillis - rowBackfillAt) >= RETRY_TTL_MS
            if (rowTtlOk) {
                singleSymbolAttemptCache[norm] = nowMillis
                resolved = networkSemaphore.withPermit {
                    fetchYahooReturn3Y(norm, liveLtp)
                        ?: fetchScreenerReturn3Y(norm.substringBefore('.'))
                }
            }
        } else {
            singleSymbolAttemptCache[norm] = nowMillis
        }

        if (resolved != null) {
            if (existingRow != null && dao != null && existingRow.return3Y == null) {
                runCatching {
                    dao.upsertAll(
                        listOf(
                            existingRow.copy(
                                return3Y = resolved.perf3Y,
                                cagr3Y = resolved.cagr3Y,
                                perf3YBackfilledAtMillis = nowMillis
                            )
                        )
                    )
                }
            }
            if (snapshotDao != null) {
                runCatching { snapshotDao.updatePerf3y(norm, resolved.perf3Y) }
            }
            onPersistedSnapshotPerf3Y?.invoke(norm, resolved.perf3Y)
            UnifiedScoreEngine.publishReturn3YUpdates(mapOf(norm to resolved.perf3Y))
        } else if (existingRow != null && dao != null) {
            runCatching {
                dao.upsertAll(listOf(existingRow.copy(perf3YBackfilledAtMillis = nowMillis)))
            }
        }
        resolved
    }

    private suspend fun tryDeriveFromCachedCandles(
        offlineCacheDao: OfflineCacheDao,
        symbol: String,
        liveLtp: Double
    ): Return3YResult? {
        return runCatching {
            val cachedRows = offlineCacheDao.getAllChartCandlesForSymbol(symbol)
            val bestRow = cachedRows.firstOrNull {
                it.periodKey.contains("5Y", ignoreCase = true) || it.periodKey.contains("Y5", ignoreCase = true)
            } ?: cachedRows.firstOrNull {
                it.periodKey.contains("MAX", ignoreCase = true) || it.periodKey.contains("ALL", ignoreCase = true)
            } ?: cachedRows.firstOrNull {
                it.periodKey.contains("3Y", ignoreCase = true) || it.periodKey.contains("Y3", ignoreCase = true)
            } ?: return@runCatching null
            val payload = bestRow.candlesCompact.trim()
            if (payload.isEmpty() || payload == "[]") return@runCatching null

            val tsList = ArrayList<Long>()
            val closeList = ArrayList<Double?>()
            if (payload.startsWith("[")) {
                val arr = jsonParser.parseToJsonElement(payload).jsonArray
                for (el in arr) {
                    val obj = el.jsonObject
                    val ts = obj["timestampSec"]?.jsonPrimitive?.content?.toLongOrNull() ?: continue
                    val close = obj["close"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: continue
                    tsList.add(ts)
                    closeList.add(close)
                }
            } else {
                // Compact CSV format: ts,o,h,l,c,v;...
                var rowStart = 0
                val len = payload.length
                while (rowStart < len) {
                    val semi = payload.indexOf(';', rowStart)
                    val rowEnd = if (semi == -1) len else semi
                    if (rowEnd > rowStart) {
                        val c1 = payload.indexOf(',', rowStart)
                        val c2 = if (c1 in rowStart until rowEnd) payload.indexOf(',', c1 + 1) else -1
                        val c3 = if (c2 in (c1 + 1) until rowEnd) payload.indexOf(',', c2 + 1) else -1
                        val c4 = if (c3 in (c2 + 1) until rowEnd) payload.indexOf(',', c3 + 1) else -1
                        val c5 = if (c4 in (c3 + 1) until rowEnd) payload.indexOf(',', c4 + 1) else -1
                        if (c5 in (c4 + 1) until rowEnd) {
                            val ts = payload.substring(rowStart, c1).trim().toLongOrNull()
                            val close = payload.substring(c4 + 1, c5).trim().toDoubleOrNull()
                            if (ts != null && close != null && close.isFinite() && close > 0.0) {
                                tsList.add(ts)
                                closeList.add(close)
                            }
                        }
                    }
                    rowStart = if (semi == -1) len else semi + 1
                }
            }
            computeReturn3YFromSeries(tsList, closeList, liveLtp)
        }.getOrNull()
    }

    internal fun fetchYahooReturn3Y(symbol: String, liveLtp: Double): Return3YResult? {
        val clean = symbol.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return null
        val yahooSymbol = if (clean.endsWith(".NS") || clean.endsWith(".BO")) clean else "$clean.NS"
        val encoded = URLEncoder.encode(yahooSymbol, "UTF-8")
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$encoded?range=5y&interval=1mo"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use null
                parseYahooChartReturn3Y(body, liveLtp)
            }
        }.getOrNull()
    }

    internal fun parseYahooChartReturn3Y(jsonBody: String, liveLtp: Double): Return3YResult? {
        return runCatching {
            val root = jsonParser.parseToJsonElement(jsonBody).jsonObject
            val resultObj = root["chart"]?.jsonObject
                ?.get("result")?.jsonArray
                ?.firstOrNull()?.jsonObject ?: return@runCatching null

            val tsArray = resultObj["timestamp"]?.jsonArray ?: return@runCatching null
            val indicators = resultObj["indicators"]?.jsonObject ?: return@runCatching null
            val quoteCloses = indicators["quote"]?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("close")?.jsonArray
            val adjCloses = indicators["adjclose"]?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("adjclose")?.jsonArray

            val timestamps = ArrayList<Long>(tsArray.size)
            val closes = ArrayList<Double?>(tsArray.size)
            for (i in 0 until tsArray.size) {
                val ts = tsArray[i].jsonPrimitive.content.toLongOrNull() ?: continue
                val close = quoteCloses?.getOrNull(i)?.jsonPrimitive?.content?.toDoubleOrNull()
                    ?: adjCloses?.getOrNull(i)?.jsonPrimitive?.content?.toDoubleOrNull()
                timestamps.add(ts)
                closes.add(close)
            }
            computeReturn3YFromSeries(timestamps, closes, liveLtp)
        }.getOrNull()
    }

    private fun fetchScreenerReturn3Y(ticker: String): Return3YResult? {
        val clean = ticker.trim().uppercase(Locale.US).substringBefore('.')
        if (clean.isEmpty()) return null
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val urls = listOf(
            "https://www.screener.in/company/$encoded/consolidated/",
            "https://www.screener.in/company/$encoded/"
        )
        for (url in urls) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html")
                .build()
            val cagr = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val html = resp.body?.string().orEmpty()
                    if (html.isBlank()) return@use null
                    parseScreenerCagr3Y(html)
                }
            }.getOrNull()
            if (cagr != null) {
                val perf3Y = ((1.0 + cagr / 100.0).pow(3.0) - 1.0) * 100.0
                if (perf3Y.isFinite()) {
                    return Return3YResult(perf3Y = perf3Y, cagr3Y = cagr)
                }
            }
        }
        return null
    }

    internal fun parseScreenerCagr3Y(html: String): Double? {
        val idx = html.indexOf("Stock Price CAGR", ignoreCase = true)
        if (idx < 0) return null
        val snippet = html.substring(idx, minOf(html.length, idx + 800))
        val match = screenerCagrRegex.find(snippet) ?: screenerCagrFallbackRegex.find(snippet)
        return match?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
