package com.example.data.remote

import android.util.Log
import com.example.data.local.MarketPulseEventDao
import com.example.data.local.MarketPulseEventEntity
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
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

enum class PulseEventSentiment {
    CRITICAL,
    POSITIVE,
    NEUTRAL
}

enum class StockEventType(val label: String) {
    PENALTY_ALERT("Penalty / Alert"),
    ORDER_POSITIVE("Order / Positive"),
    EARNINGS("Earnings"),
    DIVIDEND("Dividend"),
    SPLIT("Split"),
    BONUS("Bonus"),
    BOARD_MEETING("Board Meeting"),
    AGM("AGM"),
    COMPLIANCE("Compliance")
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
    val isUpcoming: Boolean,
    val summary: String = "",
    val attachmentUrl: String? = null,
    val sentiment: PulseEventSentiment = PulseEventSentiment.NEUTRAL,
    val isRoutine: Boolean = false
)

/**
 * Fetches Regulation 30 corporate announcements and corporate actions for NSE/BSE stocks:
 *  1. Primary: NSE Corporate Announcements API (`/api/corporate-announcements?index=equities&symbol=`)
 *     using the cookie-warmed NSE session — captures GST/tax penalty orders, SEBI notices,
 *     litigation, order wins, acquisitions, board outcomes, and results.
 *  2. Fallback: Screener.in `#documents` announcements HTML parser whenever NSE returns empty or
 *     is blocked for a symbol.
 *  3. Merged with NSE Corporate Actions (Dividend/Bonus/Split/AGM/Board Meeting) and Yahoo
 *     `calendarEvents`, deduplicated by `(ticker, dateLabel, normalizedTitle)`, and persisted in
 *     Room (`market_pulse_events`) with a 45-minute TTL completely isolated from QuoteHub polling.
 */
object StockEventsRepository {

    private const val TAG = "StockEventsRepo"
    private const val CACHE_TTL_MS = 45 * 60 * 1000L
    private const val SESSION_TTL_MS = 10 * 60 * 1000L
    private const val MAX_SYMBOLS = 20
    private const val MAX_ANNOUNCEMENTS_PER_SYMBOL = 15
    private const val ANNOUNCEMENTS_LOOKBACK_MS = 30L * 86_400_000L
    private const val PAST_WINDOW_MS = 60L * 86_400_000L
    private const val FUTURE_WINDOW_MS = 180L * 86_400_000L
    private const val PRUNE_OLDER_THAN_MS = 90L * 86_400_000L

    private data class SymbolCacheEntry(
        val fetchedAtMillis: Long,
        val events: List<StockCorporateEvent>
    )

    @Volatile
    private var pulseDao: MarketPulseEventDao? = null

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
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun attachDao(dao: MarketPulseEventDao) {
        pulseDao = dao
    }

    /**
     * Reads cached Market Pulse events from Room immediately so the UI renders prior filings
     * instantaneously before any network refresh completes.
     */
    suspend fun loadCachedEvents(symbols: List<String>): List<StockCorporateEvent> =
        withContext(Dispatchers.IO) {
            val tickers = symbols.mapNotNull { normalizeTicker(it) }.distinct().take(MAX_SYMBOLS)
            if (tickers.isEmpty()) return@withContext emptyList()
            val dao = pulseDao ?: return@withContext emptyList()
            val rows = runCatching { dao.getByTickers(tickers) }.getOrDefault(emptyList())
            val now = System.currentTimeMillis()
            val dayStartMillis = startOfIstDayMillis(now)
            rows.map { it.toDomain(dayStartMillis) }
                .sortedWith(compareByDescending<StockCorporateEvent> { it.eventDateMillis }.thenBy { it.ticker })
        }

    suspend fun fetchCorporateEvents(
        symbols: List<String>,
        forceRefresh: Boolean = false
    ): Result<List<StockCorporateEvent>> = withContext(Dispatchers.IO) {
        val cleaned = symbols
            .mapNotNull { raw ->
                val trimmed = raw.trim().uppercase(Locale.US)
                if (trimmed.isEmpty()) return@mapNotNull null
                val ticker = normalizeTicker(trimmed) ?: return@mapNotNull null
                val fullSym = if (trimmed.contains('.')) trimmed else "$ticker.NS"
                ticker to fullSym
            }
            .distinctBy { it.first }
            .take(MAX_SYMBOLS)

        if (cleaned.isEmpty()) {
            return@withContext Result.success(emptyList())
        }

        val now = System.currentTimeMillis()
        val dao = pulseDao
        val roomRowsByTicker: Map<String, List<MarketPulseEventEntity>> = if (dao != null) {
            runCatching { dao.getByTickers(cleaned.map { it.first }) }
                .getOrDefault(emptyList())
                .groupBy { it.ticker }
        } else {
            emptyMap()
        }
        val dayStartMillis = startOfIstDayMillis(now)

        val toFetch = ArrayList<Pair<String, String>>()
        val aggregated = ArrayList<StockCorporateEvent>()

        for (pair in cleaned) {
            val ticker = pair.first
            val memCached = symbolCache[ticker]
            val roomRows = roomRowsByTicker[ticker].orEmpty()
            val roomFetchedAt = roomRows.maxOfOrNull { it.fetchedAtMillis } ?: 0L

            when {
                !forceRefresh && memCached != null && (now - memCached.fetchedAtMillis) < CACHE_TTL_MS -> {
                    aggregated.addAll(memCached.events)
                }
                !forceRefresh && roomRows.isNotEmpty() && (now - roomFetchedAt) < CACHE_TTL_MS -> {
                    val domainList = roomRows.map { it.toDomain(dayStartMillis) }
                    symbolCache[ticker] = SymbolCacheEntry(roomFetchedAt, domainList)
                    aggregated.addAll(domainList)
                }
                else -> {
                    toFetch.add(pair)
                }
            }
        }

        if (toFetch.isNotEmpty()) {
            runCatching { ensureNseSessionWarmed() }
            val fetchedPairs = coroutineScope {
                toFetch.map { (ticker, fullSymbol) ->
                    async {
                        fetchSemaphore.withPermit {
                            val freshEvents = fetchSingleSymbolEvents(ticker, fullSymbol, now)
                            val finalEvents = if (freshEvents.isNotEmpty()) {
                                freshEvents
                            } else {
                                // Keep previously cached Room filings on transient network failures
                                roomRowsByTicker[ticker].orEmpty().map { it.toDomain(dayStartMillis) }
                            }
                            if (finalEvents.isNotEmpty()) {
                                symbolCache[ticker] = SymbolCacheEntry(
                                    fetchedAtMillis = now,
                                    events = finalEvents
                                )
                            }
                            ticker to (freshEvents.isNotEmpty() to finalEvents)
                        }
                    }
                }.awaitAll()
            }

            for ((ticker, pairResult) in fetchedPairs) {
                val (hadFreshNetworkData, events) = pairResult
                aggregated.addAll(events)
                if (dao != null && hadFreshNetworkData) {
                    runCatching {
                        dao.deleteByTicker(ticker)
                        dao.upsertAll(events.map { it.toEntity(now) })
                    }.onFailure { err ->
                        Log.w(TAG, "Failed persisting MarketPulse events for $ticker: ${err.message}")
                    }
                }
            }

            if (dao != null) {
                runCatching {
                    dao.pruneOld(
                        cutoffMillis = now - PRUNE_OLDER_THAN_MS,
                        staleBeforeMillis = now - CACHE_TTL_MS * 2
                    )
                }
            }
        }

        val deduped = deduplicateEvents(aggregated)
            .map { ev -> ev.copy(isUpcoming = ev.eventDateMillis >= dayStartMillis) }
            // Strict filing timestamp DESC so critical recent filings (e.g. 22 Dec GST order) appear at the very top
            .sortedWith(
                compareByDescending<StockCorporateEvent> { it.eventDateMillis }
                    .thenBy { sentimentPriority(it.sentiment) }
                    .thenBy { it.ticker }
            )

        Result.success(deduped)
    }

    private suspend fun fetchSingleSymbolEvents(
        ticker: String,
        fullSymbol: String,
        nowMillis: Long
    ): List<StockCorporateEvent> {
        val results = ArrayList<StockCorporateEvent>()
        val dayStartMillis = startOfIstDayMillis(nowMillis)
        val announcementsMinTs = nowMillis - ANNOUNCEMENTS_LOOKBACK_MS
        val actionsMinTs = nowMillis - PAST_WINDOW_MS
        val maxTs = nowMillis + FUTURE_WINDOW_MS

        // 1. Primary: NSE Corporate Announcements API (Regulation 30 filings — penalties, orders, results, etc.)
        val nseAnnouncements = runCatching {
            fetchNseCorporateAnnouncements(
                ticker = ticker,
                fullSymbol = fullSymbol,
                minTs = announcementsMinTs,
                maxTs = maxTs,
                dayStartMillis = dayStartMillis
            )
        }.onFailure { e ->
            Log.d(TAG, "NSE corporate announcements failed for $ticker: ${e.message}")
        }.getOrDefault(emptyList())

        if (nseAnnouncements.isNotEmpty()) {
            results.addAll(nseAnnouncements)
        } else {
            // 2. Fallback: Screener.in #documents announcements HTML parser when NSE returns empty or is blocked
            val screenerAnnouncements = runCatching {
                fetchScreenerAnnouncementsFallback(
                    ticker = ticker,
                    fullSymbol = fullSymbol,
                    minTs = announcementsMinTs,
                    maxTs = maxTs,
                    nowMillis = nowMillis,
                    dayStartMillis = dayStartMillis
                )
            }.onFailure { e ->
                Log.d(TAG, "Screener announcements fallback failed for $ticker: ${e.message}")
            }.getOrDefault(emptyList())
            results.addAll(screenerAnnouncements)
        }

        // 3. Merge NSE Corporate Actions (Dividend, Bonus, Split, AGM, Board Meeting)
        runCatching {
            val encoded = URLEncoder.encode(ticker, "UTF-8")
            val url = "https://www.nseindia.com/api/corporates-corporateActions?index=equities&symbol=$encoded"
            val body = executeGet(
                url = url,
                referer = "https://www.nseindia.com/get-quotes/equity?symbol=$encoded",
                accept = "application/json"
            )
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
                        if (ts < actionsMinTs || ts > maxTs) continue
                        val meta = classifyAnnouncement(subject, "")
                        val dateLabel = formatDisplayDate(ts)
                        val title = cleanTitle(subject)
                        val idKey = normalizedTitleKey(title)
                        results.add(
                            StockCorporateEvent(
                                id = "nse_ca_${ticker}_${dateLabel}_$idKey",
                                symbol = fullSymbol,
                                ticker = ticker,
                                type = meta.type,
                                eventDateMillis = ts,
                                dateLabel = dateLabel,
                                shortNote = title,
                                source = "NSE",
                                isUpcoming = ts >= dayStartMillis,
                                summary = subject,
                                attachmentUrl = null,
                                sentiment = meta.sentiment,
                                isRoutine = meta.isRoutine
                            )
                        )
                    }
                }
            }
        }.onFailure { e ->
            Log.d(TAG, "NSE corporate actions failed for $ticker: ${e.message}")
        }

        // 4. Complement: Yahoo Finance calendarEvents (Earnings & Ex-Dividend dates)
        runCatching {
            val yahooEvents = fetchYahooCalendarEvents(
                ticker = ticker,
                fullSymbol = fullSymbol,
                dayStartMillis = dayStartMillis,
                minTs = actionsMinTs,
                maxTs = maxTs
            )
            results.addAll(yahooEvents)
        }.onFailure { e ->
            Log.d(TAG, "Yahoo calendarEvents failed for $ticker: ${e.message}")
        }

        return results
    }

    private fun fetchNseCorporateAnnouncements(
        ticker: String,
        fullSymbol: String,
        minTs: Long,
        maxTs: Long,
        dayStartMillis: Long
    ): List<StockCorporateEvent> {
        val encoded = URLEncoder.encode(ticker, "UTF-8")
        val url = "https://www.nseindia.com/api/corporate-announcements?index=equities&symbol=$encoded"
        val body = executeGet(
            url = url,
            referer = "https://www.nseindia.com/get-quotes/equity?symbol=$encoded",
            accept = "application/json"
        ) ?: return emptyList()

        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        if (arr.length() == 0) return emptyList()

        val out = ArrayList<StockCorporateEvent>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_ANNOUNCEMENTS_PER_SYMBOL) break
            val obj = arr.optJSONObject(i) ?: continue
            val desc = obj.optString("desc").trim()
            val attchText = obj.optString("attchmntText").trim()
            if (desc.isBlank() && attchText.isBlank()) continue

            val rawDate = obj.optString("an_dt")
                .ifBlank { obj.optString("sort_date") }
                .trim()
            val ts = parseFlexibleDateMillis(rawDate)
                ?: obj.optString("sort_date").trim().takeIf { it.isNotBlank() }?.let { parseFlexibleDateMillis(it) }
                ?: continue
            if (ts < minTs || ts > maxTs) continue

            val attchUrl = obj.optString("attchmntFile").trim()
                .takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
                ?.let { if (it.startsWith("http://", ignoreCase = true)) "https://" + it.removePrefix("http://") else it }

            val title = cleanTitle(desc.ifBlank { attchText })
            val summary = cleanSummary(attchText.ifBlank { desc })
            val meta = classifyAnnouncement(desc, attchText)
            val dateLabel = formatDisplayDate(ts)
            val idKey = normalizedTitleKey(title)

            out.add(
                StockCorporateEvent(
                    id = "nse_ann_${ticker}_${ts}_$idKey",
                    symbol = fullSymbol,
                    ticker = ticker,
                    type = meta.type,
                    eventDateMillis = ts,
                    dateLabel = dateLabel,
                    shortNote = title,
                    source = "NSE",
                    isUpcoming = ts >= dayStartMillis,
                    summary = summary,
                    attachmentUrl = attchUrl,
                    sentiment = meta.sentiment,
                    isRoutine = meta.isRoutine
                )
            )
        }
        return out
    }

    /**
     * Lightweight fallback HTML parser for Screener.in `#documents` Announcements section.
     * Invoked ONLY when NSE Corporate Announcements returns empty or is blocked for a symbol.
     */
    private fun fetchScreenerAnnouncementsFallback(
        ticker: String,
        fullSymbol: String,
        minTs: Long,
        maxTs: Long,
        nowMillis: Long,
        dayStartMillis: Long
    ): List<StockCorporateEvent> {
        val encoded = URLEncoder.encode(ticker, "UTF-8")
        val urls = listOf(
            "https://www.screener.in/company/$encoded/",
            "https://www.screener.in/company/$encoded/consolidated/"
        )
        for (url in urls) {
            val html = executeGet(
                url = url,
                referer = "https://www.screener.in/",
                accept = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            )
            if (html.isNullOrBlank()) continue
            val parsed = parseScreenerAnnouncementsHtml(
                html = html,
                ticker = ticker,
                fullSymbol = fullSymbol,
                minTs = minTs,
                maxTs = maxTs,
                nowMillis = nowMillis,
                dayStartMillis = dayStartMillis
            )
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    internal fun parseScreenerAnnouncementsHtml(
        html: String,
        ticker: String,
        fullSymbol: String,
        minTs: Long,
        maxTs: Long,
        nowMillis: Long,
        dayStartMillis: Long
    ): List<StockCorporateEvent> {
        // Focus on the #documents / Announcements block so unrelated page links are ignored
        val docIdx = html.indexOf("id=\"documents\"", ignoreCase = true)
            .takeIf { it >= 0 }
            ?: html.indexOf("id='documents'", ignoreCase = true)
                .takeIf { it >= 0 }
            ?: return emptyList()
        val scopedHtml = html.substring(docIdx, minOf(html.length, docIdx + 60_000))
        val annIdx = scopedHtml.indexOf("Announcements", ignoreCase = true)
            .takeIf { it >= 0 } ?: 0
        val afterHeading = scopedHtml.substring(annIdx, minOf(scopedHtml.length, annIdx + 30_000))

        val ulStart = afterHeading.indexOf("<ul", ignoreCase = true)
        if (ulStart < 0) return emptyList()
        val ulEnd = afterHeading.indexOf("</ul>", startIndex = ulStart, ignoreCase = true)
        if (ulEnd < 0) return emptyList()
        val listHtml = afterHeading.substring(ulStart, ulEnd)

        val liRegex = Regex("<li[^>]*>(.*?)</li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val anchorRegex = Regex("<a[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val datePrefixRegex = Regex("^(\\d{1,2}\\s+[A-Za-z]{3}(?:\\s+\\d{4})?)\\s*[-–—:]?\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)

        val out = ArrayList<StockCorporateEvent>()
        for (liMatch in liRegex.findAll(listHtml)) {
            if (out.size >= MAX_ANNOUNCEMENTS_PER_SYMBOL) break
            val liBody = liMatch.groupValues[1]
            val anchorMatch = anchorRegex.find(liBody) ?: continue
            val rawHref = anchorMatch.groupValues[1].trim()
            val resolvedUrl = when {
                rawHref.startsWith("https://", ignoreCase = true) -> rawHref
                rawHref.startsWith("http://", ignoreCase = true) -> "https://" + rawHref.removePrefix("http://")
                rawHref.startsWith("/") -> "https://www.screener.in$rawHref"
                else -> null
            }

            val anchorInner = anchorMatch.groupValues[2]
            // Split anchor text into title (before subtitle div/span) and summary snippet
            val subIdx = Regex("<div[^>]*class=[\"'][^\"']*(?:ink-600|smaller|sub)[^\"']*[\"'][^>]*>(.*?)</div>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                .find(anchorInner)
            val titleRaw = if (subIdx != null) {
                anchorInner.substring(0, subIdx.range.first)
            } else {
                anchorInner.substringBefore("<div").substringBefore("<span")
            }
            val summaryRaw = subIdx?.groupValues?.get(1)
                ?: liBody.removeRange(anchorMatch.range)

            val title = cleanTitle(stripHtml(titleRaw))
            if (title.isBlank()) continue
            val combinedDetail = stripHtml(summaryRaw).trim()
            val dateMatch = datePrefixRegex.find(combinedDetail)
            val dateStr = dateMatch?.groupValues?.get(1)?.trim().orEmpty()
            val summaryText = cleanSummary(
                if (dateMatch != null) dateMatch.groupValues[2].trim() else combinedDetail
            )
            val ts = parseScreenerDateMillis(dateStr, nowMillis) ?: continue
            if (ts < minTs || ts > maxTs) continue

            val meta = classifyAnnouncement(title, summaryText)
            val dateLabel = formatDisplayDate(ts)
            val idKey = normalizedTitleKey(title)

            out.add(
                StockCorporateEvent(
                    id = "scr_ann_${ticker}_${dateLabel}_$idKey",
                    symbol = fullSymbol,
                    ticker = ticker,
                    type = meta.type,
                    eventDateMillis = ts,
                    dateLabel = dateLabel,
                    shortNote = title,
                    source = "Screener",
                    isUpcoming = ts >= dayStartMillis,
                    summary = summaryText.ifBlank { title },
                    attachmentUrl = resolvedUrl,
                    sentiment = meta.sentiment,
                    isRoutine = meta.isRoutine
                )
            )
        }
        return out
    }

    private suspend fun fetchYahooCalendarEvents(
        ticker: String,
        fullSymbol: String,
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
                        isUpcoming = ts >= dayStartMillis,
                        summary = note,
                        sentiment = PulseEventSentiment.NEUTRAL,
                        isRoutine = false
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
                    isUpcoming = exDivTs >= dayStartMillis,
                    summary = "Ex-dividend date for $ticker",
                    sentiment = PulseEventSentiment.POSITIVE,
                    isRoutine = false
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
            executeGet(
                url = "https://www.nseindia.com/",
                referer = "https://www.nseindia.com/",
                accept = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            )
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

    private fun executeGet(
        url: String,
        referer: String? = null,
        accept: String = "application/json, text/plain, */*"
    ): String? {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", NetworkModule.BROWSER_USER_AGENT)
            .header("Accept", accept)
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

    internal data class AnnouncementClassification(
        val type: StockEventType,
        val sentiment: PulseEventSentiment,
        val isRoutine: Boolean
    )

    internal fun classifyAnnouncement(title: String, summary: String): AnnouncementClassification {
        val text = "$title $summary".lowercase(Locale.US)

        // 1. Check routine compliance certificates FIRST so e.g. "Certificate under Reg. 74(5) of SEBI (DP)"
        // is never misclassified as a critical SEBI penalty/enforcement alert.
        val isRoutineCompliance = text.contains("reg. 74") ||
            text.contains("reg 74") ||
            text.contains("regulation 74") ||
            text.contains("sebi (dp)") ||
            text.contains("depositories and participants") ||
            text.contains("newspaper publication") ||
            text.contains("loss of share certificate") ||
            text.contains("duplicate share") ||
            text.contains("closure of trading window") ||
            text.contains("trading window") ||
            text.contains("postal ballot notice") ||
            text.contains("esop") && text.contains("intimation")

        // 2. Critical / Penalty / Negative Regulatory & Litigation keywords
        val isCritical = text.contains("penalty") ||
            text.contains("gst") ||
            text.contains("tax demand") ||
            text.contains("show cause") ||
            text.contains("litigation") ||
            text.contains("default") ||
            text.contains("fraud") ||
            text.contains("fine ") ||
            text.contains("fined") ||
            text.contains("imposition of fine") ||
            text.contains("suspension") ||
            text.contains("order received") ||
            text.contains("income tax order") ||
            text.contains("customs order") ||
            text.contains("insolvency") ||
            text.contains("nclt") ||
            (!isRoutineCompliance && (
                text.contains("sebi order") ||
                    text.contains("sebi penalty") ||
                    text.contains("sebi fine") ||
                    text.contains("sebi notice") ||
                    text.contains("sebi warning") ||
                    text.contains("sebi adjudication") ||
                    text.contains("sebi action") ||
                    text.contains("sebi show")
                ))

        if (isCritical) {
            return AnnouncementClassification(
                type = StockEventType.PENALTY_ALERT,
                sentiment = PulseEventSentiment.CRITICAL,
                isRoutine = false
            )
        }

        // 3. Routine spam compliance items
        if (isRoutineCompliance) {
            return AnnouncementClassification(
                type = StockEventType.COMPLIANCE,
                sentiment = PulseEventSentiment.NEUTRAL,
                isRoutine = true
            )
        }

        // 4. Positive / Order / Corporate Action keywords
        if (text.contains("bonus")) {
            return AnnouncementClassification(StockEventType.BONUS, PulseEventSentiment.POSITIVE, false)
        }
        if (text.contains("dividend") || text.contains("interim div") || text.contains("final div")) {
            return AnnouncementClassification(StockEventType.DIVIDEND, PulseEventSentiment.POSITIVE, false)
        }
        if (text.contains("order win") ||
            text.contains("bagged") ||
            text.contains("awarded") ||
            text.contains("work order") ||
            text.contains("purchase order") ||
            text.contains("contract") ||
            text.contains("acquisition") ||
            text.contains("buyback") ||
            text.contains("allotment")
        ) {
            return AnnouncementClassification(StockEventType.ORDER_POSITIVE, PulseEventSentiment.POSITIVE, false)
        }

        // 5. Neutral structural / scheduled events
        if (text.contains("split") || text.contains("sub-division") || text.contains("sub division")) {
            return AnnouncementClassification(StockEventType.SPLIT, PulseEventSentiment.NEUTRAL, false)
        }
        if (text.contains("agm") || text.contains("annual general meeting")) {
            return AnnouncementClassification(StockEventType.AGM, PulseEventSentiment.NEUTRAL, false)
        }
        if (text.contains("financial result") ||
            text.contains("quarterly result") ||
            text.contains("earnings") ||
            text.contains("audited result") ||
            text.contains("unaudited result")
        ) {
            return AnnouncementClassification(StockEventType.EARNINGS, PulseEventSentiment.NEUTRAL, false)
        }
        if (text.contains("board meeting")) {
            return AnnouncementClassification(StockEventType.BOARD_MEETING, PulseEventSentiment.NEUTRAL, false)
        }

        val isLowImpactRoutine = text.contains("con. call") ||
            text.contains("conference call") ||
            text.contains("investor meet") ||
            text.contains("analyst") ||
            text.contains("shareholder") && text.contains("notice")
        return AnnouncementClassification(
            type = StockEventType.COMPLIANCE,
            sentiment = PulseEventSentiment.NEUTRAL,
            isRoutine = isLowImpactRoutine
        )
    }

    internal fun classifyEventType(rawText: String): StockEventType? =
        classifyAnnouncement(rawText, "").type

    private fun deduplicateEvents(events: List<StockCorporateEvent>): List<StockCorporateEvent> {
        val map = LinkedHashMap<String, StockCorporateEvent>()
        for (ev in events) {
            val key = "${ev.ticker}|${ev.dateLabel}|${normalizedTitleKey(ev.shortNote)}"
            val existing = map[key]
            if (existing == null) {
                map[key] = ev
            } else {
                // Keep the richer entry (prefers one with PDF URL, longer summary, or higher sentiment priority)
                val evScore = (if (!ev.attachmentUrl.isNullOrBlank()) 4 else 0) +
                    (if (ev.summary.length > existing.summary.length + 10) 2 else 0) +
                    (if (ev.source == "NSE") 1 else 0)
                val exScore = (if (!existing.attachmentUrl.isNullOrBlank()) 4 else 0) +
                    (if (existing.summary.length > ev.summary.length + 10) 2 else 0) +
                    (if (existing.source == "NSE") 1 else 0)
                if (evScore > exScore) {
                    map[key] = ev
                }
            }
        }
        return map.values.toList()
    }

    private fun sentimentPriority(sentiment: PulseEventSentiment): Int = when (sentiment) {
        PulseEventSentiment.CRITICAL -> 0
        PulseEventSentiment.POSITIVE -> 1
        PulseEventSentiment.NEUTRAL -> 2
    }

    private fun normalizeTicker(raw: String): String? {
        val ticker = raw.trim().uppercase(Locale.US)
            .substringBefore('.')
            .replace(Regex("[^A-Z0-9&-]"), "")
        return ticker.takeIf { it.length >= 2 }
    }

    private fun normalizedTitleKey(title: String): String =
        title.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .take(48)

    private fun cleanTitle(raw: String): String {
        val singleLine = stripHtml(raw).replace(Regex("\\s+"), " ").trim()
        return if (singleLine.length <= 120) singleLine else singleLine.take(117).trimEnd() + "…"
    }

    private fun cleanSummary(raw: String): String {
        return stripHtml(raw).replace(Regex("\\s+"), " ").trim().take(1200)
    }

    private fun stripHtml(input: String): String {
        if (input.isEmpty()) return ""
        return input
            .replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), " ")
            .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace("&#x27;", "'")
            .replace(Regex("&#(\\d+);")) { match ->
                match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: " "
            }
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun parseScreenerDateMillis(dateStr: String, nowMillis: Long): Long? {
        if (dateStr.isBlank()) return null
        val full = parseFlexibleDateMillis(dateStr)
        if (full != null) return full
        // Handle "22 Dec" (no year) by inferring the closest non-future year
        val nowCal = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply { timeInMillis = nowMillis }
        val currentYear = nowCal.get(Calendar.YEAR)
        val withYear = "$dateStr $currentYear"
        val parsed = parseFlexibleDateMillis(withYear) ?: return null
        return if (parsed > nowMillis + 2L * 86_400_000L) {
            parseFlexibleDateMillis("$dateStr ${currentYear - 1}")
        } else {
            parsed
        }
    }

    private fun parseFlexibleDateMillis(raw: String): Long? {
        val clean = raw.trim()
        if (clean.isEmpty() || clean == "-" || clean.equals("null", ignoreCase = true)) return null
        val patterns = listOf(
            "dd-MMM-yyyy HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "dd-MMM-yyyy HH:mm",
            "dd-MMM-yyyy",
            "dd MMM yyyy",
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
        val cal = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun StockCorporateEvent.toEntity(fetchedAtMillis: Long): MarketPulseEventEntity =
        MarketPulseEventEntity(
            id = id,
            symbol = symbol,
            ticker = ticker,
            type = type.name,
            sentiment = sentiment.name,
            eventDateMillis = eventDateMillis,
            dateLabel = dateLabel,
            title = shortNote,
            summary = summary,
            source = source,
            attachmentUrl = attachmentUrl,
            isUpcoming = isUpcoming,
            isRoutine = isRoutine,
            fetchedAtMillis = fetchedAtMillis
        )

    private fun MarketPulseEventEntity.toDomain(dayStartMillis: Long): StockCorporateEvent {
        val resolvedType = runCatching { StockEventType.valueOf(type) }
            .getOrDefault(StockEventType.COMPLIANCE)
        val resolvedSentiment = runCatching { PulseEventSentiment.valueOf(sentiment) }
            .getOrDefault(PulseEventSentiment.NEUTRAL)
        return StockCorporateEvent(
            id = id,
            symbol = symbol,
            ticker = ticker,
            type = resolvedType,
            eventDateMillis = eventDateMillis,
            dateLabel = dateLabel,
            shortNote = title,
            source = source,
            isUpcoming = eventDateMillis >= dayStartMillis,
            summary = summary,
            attachmentUrl = attachmentUrl,
            sentiment = resolvedSentiment,
            isRoutine = isRoutine
        )
    }

    @Suppress("unused")
    internal fun isRecentDeltaPositive(value: Double): Boolean = abs(value) >= 0.0
}
