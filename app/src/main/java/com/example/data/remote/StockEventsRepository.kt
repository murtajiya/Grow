package com.example.data.remote

import android.util.Log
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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

enum class StockEventType(val label: String) {
    EARNINGS("Earnings"),
    DIVIDEND("Dividend"),
    SPLIT("Split"),
    BONUS("Bonus"),
    BOARD_MEETING("Board Meeting"),
    AGM("AGM")
}

data class StockCorporateEvent(
    val id: String,
    val symbol: String,
    val ticker: String,
    val type: StockEventType,
    val eventDateMillis: Long,
    val dateLabel: String,
    val shortNote: String,
    val source: String,
    val isUpcoming: Boolean
)

/**
 * Fetches upcoming and recent corporate events for NSE/BSE stocks using free cached sources:
 * NSE corporate actions + corporate announcements as primary, complemented by Yahoo Finance
 * `calendarEvents` for earnings/dividend dates. Deduplicates and caches results in memory so
 * switching tabs incurs zero duplicate network calls.
 */
object StockEventsRepository {

    private const val TAG = "StockEventsRepo"
    private const val CACHE_TTL_MS = 15 * 60 * 1000L
    private const val SESSION_TTL_MS = 10 * 60 * 1000L
    private const val MAX_SYMBOLS = 18
    private const val PAST_WINDOW_MS = 60L * 86_400_000L
    private const val FUTURE_WINDOW_MS = 180L * 86_400_000L

    private data class SymbolCacheEntry(
        val fetchedAtMillis: Long,
        val events: List<StockCorporateEvent>
    )

    private val symbolCache = ConcurrentHashMap<String, SymbolCacheEntry>()
    private val nseSessionMutex = Mutex()
    private val yahooCrumbMutex = Mutex()
    private val fetchSemaphore = Semaphore(4)

    @Volatile
    private var lastNseWarmMillis: Long = 0L

    @Volatile
    private var cachedYahooCrumb: String? = null

    @Volatile
    private var cachedYahooCrumbAtMillis: Long = 0L

    private val client: OkHttpClient by lazy {
        NetworkModule.newSharedClientBuilder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun fetchCorporateEvents(
        symbols: List<String>,
        forceRefresh: Boolean = false
    ): Result<List<StockCorporateEvent>> = withContext(Dispatchers.IO) {
        val cleaned = symbols
            .mapNotNull { raw ->
                val trimmed = raw.trim().uppercase(Locale.US)
                if (trimmed.isEmpty()) return@mapNotNull null
                val ticker = trimmed.substringBefore('.')
                    .replace(Regex("[^A-Z0-9&-]"), "")
                if (ticker.length < 2) return@mapNotNull null
                val fullSym = if (trimmed.contains('.')) trimmed else "$ticker.NS"
                ticker to fullSym
            }
            .distinctBy { it.first }
            .take(MAX_SYMBOLS)

        if (cleaned.isEmpty()) {
            return@withContext Result.success(emptyList())
        }

        val now = System.currentTimeMillis()
        val toFetch = ArrayList<Pair<String, String>>()
        val aggregated = ArrayList<StockCorporateEvent>()

        for (pair in cleaned) {
            val cached = symbolCache[pair.first]
            if (!forceRefresh && cached != null && (now - cached.fetchedAtMillis) < CACHE_TTL_MS) {
                aggregated.addAll(cached.events)
            } else {
                toFetch.add(pair)
            }
        }

        if (toFetch.isNotEmpty()) {
            runCatching { ensureNseSessionWarmed() }
            val fetchedLists = coroutineScope {
                toFetch.map { (ticker, fullSymbol) ->
                    async {
                        fetchSemaphore.withPermit {
                            val events = fetchSingleSymbolEvents(ticker, fullSymbol, now)
                            symbolCache[ticker] = SymbolCacheEntry(
                                fetchedAtMillis = now,
                                events = events
                            )
                            events
                        }
                    }
                }.awaitAll()
            }
            for (list in fetchedLists) {
                aggregated.addAll(list)
            }
        }

        val deduped = LinkedHashMap<String, StockCorporateEvent>()
        for (event in aggregated) {
            val key = "${event.ticker}|${event.type.name}|${event.dateLabel}"
            if (!deduped.containsKey(key)) {
                deduped[key] = event
            }
        }

        val dayStartMillis = startOfIstDayMillis(now)
        val normalized = deduped.values.map { ev ->
            ev.copy(isUpcoming = ev.eventDateMillis >= dayStartMillis)
        }

        // Upcoming soonest first, followed by recent past newest first
        val upcoming = normalized
            .filter { it.isUpcoming }
            .sortedWith(compareBy<StockCorporateEvent> { it.eventDateMillis }.thenBy { it.ticker })
        val recent = normalized
            .filter { !it.isUpcoming }
            .sortedWith(compareByDescending<StockCorporateEvent> { it.eventDateMillis }.thenBy { it.ticker })

        Result.success(upcoming + recent)
    }

    private suspend fun fetchSingleSymbolEvents(
        ticker: String,
        fullSymbol: String,
        nowMillis: Long
    ): List<StockCorporateEvent> {
        val results = ArrayList<StockCorporateEvent>()
        val dayStartMillis = startOfIstDayMillis(nowMillis)
        val minTs = nowMillis - PAST_WINDOW_MS
        val maxTs = nowMillis + FUTURE_WINDOW_MS

        // 1. Primary: NSE Corporate Actions API
        runCatching {
            val encoded = URLEncoder.encode(ticker, "UTF-8")
            val url = "https://www.nseindia.com/api/corporates-corporateActions?index=equities&symbol=$encoded"
            val body = executeGet(url, referer = "https://www.nseindia.com/get-quotes/equity?symbol=$encoded")
            if (!body.isNullOrBlank()) {
                val arr = runCatching { JSONArray(body) }.getOrNull()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val subject = obj.optString("subject").trim()
                        val rawDate = obj.optString("exDate")
                            .ifBlank { obj.optString("recDate") }
                            .ifBlank { obj.optString("bcStartDate") }
                            .trim()
                        val ts = parseFlexibleDateMillis(rawDate) ?: continue
                        if (ts < minTs || ts > maxTs) continue
                        val type = classifyEventType(subject) ?: continue
                        val dateLabel = formatDisplayDate(ts)
                        val note = cleanShortNote(subject)
                        results.add(
                            StockCorporateEvent(
                                id = "nse_ca_${ticker}_${type.name}_$dateLabel",
                                symbol = fullSymbol,
                                ticker = ticker,
                                type = type,
                                eventDateMillis = ts,
                                dateLabel = dateLabel,
                                shortNote = note,
                                source = "NSE",
                                isUpcoming = ts >= dayStartMillis
                            )
                        )
                    }
                }
            }
        }.onFailure { e ->
            Log.d(TAG, "NSE corporate actions failed for $ticker: ${e.message}")
        }

        // 2. Complement: Yahoo Finance calendarEvents (Earnings & Dividend dates)
        runCatching {
            val yahooEvents = fetchYahooCalendarEvents(ticker, fullSymbol, nowMillis, dayStartMillis, minTs, maxTs)
            results.addAll(yahooEvents)
        }.onFailure { e ->
            Log.d(TAG, "Yahoo calendarEvents failed for $ticker: ${e.message}")
        }

        // 3. Secondary NSE announcements if no Board Meeting / AGM / Earnings found yet
        if (results.none { it.type == StockEventType.BOARD_MEETING || it.type == StockEventType.AGM }) {
            runCatching {
                val encoded = URLEncoder.encode(ticker, "UTF-8")
                val url = "https://www.nseindia.com/api/corporate-announcements?index=equities&symbol=$encoded"
                val body = executeGet(url, referer = "https://www.nseindia.com/get-quotes/equity?symbol=$encoded")
                if (!body.isNullOrBlank()) {
                    val arr = runCatching { JSONArray(body) }.getOrNull()
                    if (arr != null) {
                        var added = 0
                        for (i in 0 until arr.length()) {
                            if (added >= 3) break
                            val obj = arr.optJSONObject(i) ?: continue
                            val desc = obj.optString("desc").trim()
                            val attchText = obj.optString("attchmntText").trim()
                            val combined = if (attchText.isNotBlank()) "$desc: $attchText" else desc
                            val type = classifyEventType(combined) ?: continue
                            val rawDate = obj.optString("an_dt")
                                .ifBlank { obj.optString("sort_date") }
                                .trim()
                            val ts = parseFlexibleDateMillis(rawDate) ?: continue
                            if (ts < minTs || ts > maxTs) continue
                            val dateLabel = formatDisplayDate(ts)
                            results.add(
                                StockCorporateEvent(
                                    id = "nse_ann_${ticker}_${type.name}_$dateLabel",
                                    symbol = fullSymbol,
                                    ticker = ticker,
                                    type = type,
                                    eventDateMillis = ts,
                                    dateLabel = dateLabel,
                                    shortNote = cleanShortNote(desc.ifBlank { attchText }),
                                    source = "NSE",
                                    isUpcoming = ts >= dayStartMillis
                                )
                            )
                            added++
                        }
                    }
                }
            }
        }

        return results
    }

    private suspend fun fetchYahooCalendarEvents(
        ticker: String,
        fullSymbol: String,
        nowMillis: Long,
        dayStartMillis: Long,
        minTs: Long,
        maxTs: Long
    ): List<StockCorporateEvent> {
        val encoded = URLEncoder.encode(fullSymbol, "UTF-8")
        val directUrl = "https://query2.finance.yahoo.com/v10/finance/quoteSummary/$encoded?modules=calendarEvents"
        var body = executeGet(directUrl)
        if (body.isNullOrBlank() || !body.contains("calendarEvents")) {
            val crumb = ensureYahooCrumb()
            if (!crumb.isNullOrBlank()) {
                val crumbUrl = "https://query1.finance.yahoo.com/v10/finance/quoteSummary/$encoded?modules=calendarEvents&crumb=${URLEncoder.encode(crumb, "UTF-8")}"
                body = executeGet(crumbUrl)
            }
        }
        if (body.isNullOrBlank()) return emptyList()

        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val cal = root.optJSONObject("quoteSummary")
            ?.optJSONArray("result")
            ?.optJSONObject(0)
            ?.optJSONObject("calendarEvents")
            ?: return emptyList()

        val out = ArrayList<StockCorporateEvent>()

        // Earnings dates
        val earningsObj = cal.optJSONObject("earnings")
        val earningsDates = earningsObj?.optJSONArray("earningsDate")
        if (earningsDates != null && earningsDates.length() > 0) {
            val rawSec = earningsDates.optJSONObject(0)?.optLong("raw", 0L) ?: 0L
            val ts = rawSec * 1000L
            if (ts in minTs..maxTs) {
                val dateLabel = formatDisplayDate(ts)
                val estAvg = earningsObj.optJSONObject("earningsAverage")
                    ?.optString("fmt")
                    ?.takeIf { it.isNotBlank() && it != "null" }
                val note = if (estAvg != null) {
                    "Quarterly results (est. EPS $estAvg)"
                } else {
                    "Expected quarterly results"
                }
                out.add(
                    StockCorporateEvent(
                        id = "yf_earn_${ticker}_$dateLabel",
                        symbol = fullSymbol,
                        ticker = ticker,
                        type = StockEventType.EARNINGS,
                        eventDateMillis = ts,
                        dateLabel = dateLabel,
                        shortNote = note,
                        source = "Yahoo",
                        isUpcoming = ts >= dayStartMillis
                    )
                )
            }
        }

        // Ex-dividend date
        val exDivRawSec = cal.optJSONObject("exDividendDate")?.optLong("raw", 0L) ?: 0L
        val exDivTs = exDivRawSec * 1000L
        if (exDivTs in minTs..maxTs) {
            val dateLabel = formatDisplayDate(exDivTs)
            out.add(
                StockCorporateEvent(
                    id = "yf_exdiv_${ticker}_$dateLabel",
                    symbol = fullSymbol,
                    ticker = ticker,
                    type = StockEventType.DIVIDEND,
                    eventDateMillis = exDivTs,
                    dateLabel = dateLabel,
                    shortNote = "Ex-dividend date",
                    source = "Yahoo",
                    isUpcoming = exDivTs >= dayStartMillis
                )
            )
        }

        return out
    }

    private suspend fun ensureNseSessionWarmed() {
        val now = System.currentTimeMillis()
        if (NetworkModule.hasSessionCookiesForHost("nseindia.com") && (now - lastNseWarmMillis) < SESSION_TTL_MS) {
            return
        }
        nseSessionMutex.withLock {
            val check = System.currentTimeMillis()
            if (NetworkModule.hasSessionCookiesForHost("nseindia.com") && (check - lastNseWarmMillis) < SESSION_TTL_MS) {
                return@withLock
            }
            executeGet("https://www.nseindia.com/", referer = "https://www.nseindia.com/")
            lastNseWarmMillis = System.currentTimeMillis()
        }
    }

    private suspend fun ensureYahooCrumb(): String? {
        val now = System.currentTimeMillis()
        cachedYahooCrumb?.takeIf { now - cachedYahooCrumbAtMillis < SESSION_TTL_MS }?.let { return it }
        return yahooCrumbMutex.withLock {
            val recheck = cachedYahooCrumb?.takeIf { System.currentTimeMillis() - cachedYahooCrumbAtMillis < SESSION_TTL_MS }
            if (recheck != null) return@withLock recheck
            runCatching {
                executeGet("https://fc.yahoo.com/")
                val crumb = executeGet("https://query1.finance.yahoo.com/v1/test/getcrumb")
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

    private fun executeGet(url: String, referer: String? = null): String? {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", NetworkModule.BROWSER_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "en-US,en;q=0.9")
        if (!referer.isNullOrBlank()) {
            builder.header("Referer", referer)
        }
        return runCatching {
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    internal fun classifyEventType(rawText: String): StockEventType? {
        val text = rawText.lowercase(Locale.US)
        return when {
            text.contains("bonus") -> StockEventType.BONUS
            text.contains("split") || text.contains("sub-division") || text.contains("sub division") -> StockEventType.SPLIT
            text.contains("dividend") || text.contains("interim div") || text.contains("final div") -> StockEventType.DIVIDEND
            text.contains("agm") || text.contains("annual general meeting") -> StockEventType.AGM
            text.contains("financial result") || text.contains("quarterly result") || text.contains("earnings") || text.contains("audited result") -> StockEventType.EARNINGS
            text.contains("board meeting") -> StockEventType.BOARD_MEETING
            else -> null
        }
    }

    private fun cleanShortNote(raw: String): String {
        val singleLine = raw.replace(Regex("\\s+"), " ").trim()
        return if (singleLine.length <= 72) singleLine else singleLine.take(69).trimEnd() + "…"
    }

    private fun parseFlexibleDateMillis(raw: String): Long? {
        val clean = raw.trim()
        if (clean.isEmpty() || clean == "-" || clean.equals("null", ignoreCase = true)) return null
        val patterns = listOf(
            "dd-MMM-yyyy",
            "dd-MMM-yyyy HH:mm:ss",
            "dd MMM yyyy",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd",
            "dd/MM/yyyy"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = MarketHoursUtil.IST_TIME_ZONE
                    isLenient = true
                }.parse(clean)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return null
    }

    private fun formatDisplayDate(millis: Long): String {
        if (millis <= 0L) return "TBD"
        return SimpleDateFormat("dd MMM yyyy", Locale.US).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }.format(Date(millis))
    }

    private fun startOfIstDayMillis(nowMillis: Long): Long {
        val cal = java.util.Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            timeInMillis = nowMillis
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    @Suppress("unused")
    internal fun isRecentDeltaPositive(value: Double): Boolean = abs(value) >= 0.0
}
