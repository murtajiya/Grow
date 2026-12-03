package com.example.data.remote

import android.util.Log
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class HeldStockQueryItem(
    val ticker: String,
    val companyName: String
)

data class PortfolioPulseArticle(
    val id: String,
    val title: String,
    val url: String,
    val publisher: String,
    val publishedAtMillis: Long,
    val relativeTimeLabel: String,
    val matchedTicker: String
)

/**
 * Lightweight Google News RSS client for the Portfolio "Market Pulse" card.
 * Dynamically queries live headlines specifically for the user's currently held stock symbols
 * without adding any latency to portfolio value or P&L calculations.
 */
object PortfolioNewsRepository {

    private const val TAG = "PortfolioNewsRepo"
    private const val CACHE_TTL_MS = 5 * 60 * 1000L
    private const val MAX_QUERY_SYMBOLS = 10
    private const val MAX_ARTICLES = 15

    private data class CacheEntry(
        val fetchedAtMillis: Long,
        val articles: List<PortfolioPulseArticle>
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val client: OkHttpClient by lazy {
        NetworkModule.newSharedClientBuilder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun fetchHeldStocksNews(
        heldStocks: List<HeldStockQueryItem>,
        forceRefresh: Boolean = false
    ): Result<List<PortfolioPulseArticle>> = withContext(Dispatchers.IO) {
        val cleaned = heldStocks
            .mapNotNull { item ->
                val cleanTicker = item.ticker
                    .substringBefore('.')
                    .trim()
                    .uppercase(Locale.US)
                    .replace(Regex("[^A-Z0-9&-]"), "")
                if (cleanTicker.length < 2) null else HeldStockQueryItem(
                    ticker = cleanTicker,
                    companyName = item.companyName.trim()
                )
            }
            .distinctBy { it.ticker }
            .take(MAX_QUERY_SYMBOLS)

        if (cleaned.isEmpty()) {
            return@withContext Result.success(emptyList())
        }

        val cacheKey = cleaned.map { it.ticker }.sorted().joinToString(",")
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = cache[cacheKey]
            if (cached != null && now - cached.fetchedAtMillis < CACHE_TTL_MS) {
                return@withContext Result.success(cached.articles)
            }
        }

        try {
            val rssUrl = buildGoogleNewsRssUrl(cleaned.map { it.ticker })
            val request = Request.Builder()
                .url(rssUrl)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept", "application/rss+xml, application/xml, text/xml;q=0.9")
                .build()

            val xmlBody = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("News feed HTTP ${response.code}")
                }
                response.body?.string().orEmpty()
            }

            if (xmlBody.isBlank()) {
                return@withContext Result.success(emptyList())
            }

            val parsed = parseRssXml(xmlBody, cleaned, now)
            cache[cacheKey] = CacheEntry(fetchedAtMillis = now, articles = parsed)
            Result.success(parsed)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch Market Pulse RSS: ${e.message}")
            val fallback = cache[cacheKey]?.articles
            if (fallback != null) {
                Result.success(fallback)
            } else {
                Result.failure(e)
            }
        }
    }

    internal fun buildGoogleNewsRssUrl(tickers: List<String>): String {
        val orClause = tickers.joinToString(" OR ")
        val rawQuery = "($orClause) stock NSE when:2d"
        val encoded = URLEncoder.encode(rawQuery, "UTF-8")
        return "https://news.google.com/rss/search?q=$encoded&hl=en-IN&gl=IN&ceid=IN:en"
    }

    private fun parseRssXml(
        xml: String,
        heldStocks: List<HeldStockQueryItem>,
        nowMillis: Long
    ): List<PortfolioPulseArticle> {
        val parser = Xml.newPullParser()
        runCatching {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        }
        parser.setInput(StringReader(xml))

        val results = ArrayList<PortfolioPulseArticle>(MAX_ARTICLES)
        val seenUrls = HashSet<String>()
        var inItem = false
        var currentTag = ""
        var title = ""
        var link = ""
        var pubDate = ""
        var source = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name?.lowercase(Locale.US).orEmpty()
                    if (name == "item") {
                        inItem = true
                        title = ""
                        link = ""
                        pubDate = ""
                        source = ""
                    } else if (inItem) {
                        currentTag = name
                    }
                }

                XmlPullParser.TEXT -> {
                    if (inItem) {
                        val text = parser.text.orEmpty()
                        when (currentTag) {
                            "title" -> title += text
                            "link" -> link += text
                            "pubdate" -> pubDate += text
                            "source" -> source += text
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val name = parser.name?.lowercase(Locale.US).orEmpty()
                    if (name == "item" && inItem) {
                        inItem = false
                        val cleanUrl = link.trim()
                        val rawTitle = title.trim()
                        if (cleanUrl.startsWith("https://", ignoreCase = true) &&
                            rawTitle.isNotEmpty() &&
                            seenUrls.add(cleanUrl)
                        ) {
                            val resolvedPublisher = source.trim().ifEmpty {
                                rawTitle.substringAfterLast(" - ", "").trim().ifEmpty { "Market News" }
                            }
                            val cleanHeadline = if (resolvedPublisher.isNotEmpty() &&
                                rawTitle.endsWith(" - $resolvedPublisher", ignoreCase = true)
                            ) {
                                rawTitle.dropLast(resolvedPublisher.length + 3).trim()
                            } else {
                                rawTitle
                            }
                            val publishedMs = parseRssDateMillis(pubDate.trim())
                            val matchedTicker = matchHeldStockTicker(cleanHeadline, heldStocks)
                            if (matchedTicker != null) {
                                results.add(
                                    PortfolioPulseArticle(
                                        id = "${matchedTicker}_${cleanUrl.hashCode()}",
                                        title = cleanHeadline,
                                        url = cleanUrl,
                                        publisher = resolvedPublisher,
                                        publishedAtMillis = publishedMs,
                                        relativeTimeLabel = formatRelativeTime(publishedMs, nowMillis),
                                        matchedTicker = matchedTicker
                                    )
                                )
                            }
                        }
                    } else if (inItem && name == currentTag) {
                        currentTag = ""
                    }
                }
            }
            eventType = parser.next()
        }

        return results
            .sortedByDescending { it.publishedAtMillis }
            .take(MAX_ARTICLES)
    }

    private fun matchHeldStockTicker(
        headline: String,
        heldStocks: List<HeldStockQueryItem>
    ): String? {
        val upperHeadline = headline.uppercase(Locale.US)
        // 1. Exact ticker word-boundary match first
        for (item in heldStocks) {
            val regex = Regex("""(^|[^A-Z0-9])${Regex.escape(item.ticker)}([^A-Z0-9]|$)""")
            if (regex.containsMatchIn(upperHeadline)) {
                return item.ticker
            }
        }
        // 2. Match distinctive company name words (skip generic suffixes)
        val ignoredWords = setOf(
            "LIMITED", "LTD", "INDIA", "INDIAN", "INDUSTRIES", "CORPORATION",
            "CORP", "ENTERPRISES", "HOLDINGS", "GROUP", "SERVICES", "FINANCE",
            "FINANCIAL", "TECHNOLOGIES", "TECH", "SOLUTIONS", "PRIVATE", "BANK"
        )
        for (item in heldStocks) {
            val words = item.companyName
                .uppercase(Locale.US)
                .split(Regex("[^A-Z0-9]+"))
                .filter { it.length >= 4 && it !in ignoredWords }
            val primaryWord = words.firstOrNull() ?: continue
            val regex = Regex("""(^|[^A-Z0-9])${Regex.escape(primaryWord)}([^A-Z0-9]|$)""")
            if (regex.containsMatchIn(upperHeadline)) {
                return item.ticker
            }
        }
        // Fallback: if single held stock query returned a relevant article, tag it to that stock
        return if (heldStocks.size == 1) heldStocks.first().ticker else null
    }

    private fun parseRssDateMillis(raw: String): Long {
        if (raw.isBlank()) return 0L
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "dd MMM yyyy HH:mm:ss zzz"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).parse(raw)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }

    private fun formatRelativeTime(publishedAtMillis: Long, nowMillis: Long): String {
        if (publishedAtMillis <= 0L) return "Recent"
        val diffSec = ((nowMillis - publishedAtMillis) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60L -> "Just now"
            diffSec < 3600L -> "${diffSec / 60L}m ago"
            diffSec < 86_400L -> "${diffSec / 3600L}h ago"
            else -> "${diffSec / 86_400L}d ago"
        }
    }
}
