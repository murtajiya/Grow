package com.example.data.remote

import com.example.data.repository.MarketUniverse
import com.example.domain.indicator.NewsSentimentAnalyzer
import com.example.domain.indicator.RawNewsHeadline
import com.example.domain.model.NewsSentimentUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

interface NewsSentimentService {
    suspend fun fetchStockNewsSentiment(
        symbol: String,
        companyName: String = "",
        forceRefresh: Boolean = false
    ): NewsSentimentUiState
}

class NewsSentimentRepository(
    private val primaryYahooApi: YahooFinanceApi = NetworkModule.yahooFinanceApi,
    private val fallbackYahooApi: YahooFinanceApi = NetworkModule.yahooFinanceFallbackApi,
    private val rssHttpClient: OkHttpClient = NetworkModule.rssHttpClient,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) : NewsSentimentService {

    private data class CachedSentiment(
        val state: NewsSentimentUiState,
        val fetchedAtMillis: Long,
        val hadCompanyName: Boolean
    )

    private data class FeedFetchResult(
        val items: List<RawNewsHeadline> = emptyList(),
        val succeeded: Boolean = false,
        val error: Throwable? = null,
        val resolvedCompanyName: String = ""
    )

    private val cache = ConcurrentHashMap<String, CachedSentiment>()

    override suspend fun fetchStockNewsSentiment(
        symbol: String,
        companyName: String,
        forceRefresh: Boolean
    ): NewsSentimentUiState {
        val cleanTicker = normalizeTicker(symbol)
        if (cleanTicker.isBlank()) {
            return NewsSentimentUiState.Empty("Select a valid stock to analyze market news.")
        }

        val initialCompanyName = resolveInitialCompanyName(cleanTicker, companyName)
        val now = clockMillis()
        val cached = cache[cleanTicker]
        val shouldUseCache = !forceRefresh &&
            cached != null &&
            (now - cached.fetchedAtMillis) < CACHE_TTL_MS &&
            !(cached.state is NewsSentimentUiState.Empty && !cached.hadCompanyName && initialCompanyName.isNotBlank())
        if (shouldUseCache) {
            return cached.state
        }

        return withContext(Dispatchers.IO) {
            // 1. Fetch Google Finance (:NSE / :BOM) and Yahoo Finance in parallel;
            //    if we already know the Indian company name, fetch Google News RSS in parallel too.
            val (googleFinanceResult, initialGoogleNewsResult, yahooResult) = coroutineScope {
                val googleFinanceDeferred = async {
                    fetchGoogleFinanceSafely(cleanTicker, clockMillis())
                }
                val googleNewsDeferred = async {
                    if (initialCompanyName.isNotBlank()) {
                        fetchRecentGoogleNewsSafely(cleanTicker, initialCompanyName, clockMillis())
                    } else {
                        null
                    }
                }
                val yahooDeferred = async {
                    fetchYahooNewsSafely(cleanTicker)
                }
                Triple(
                    googleFinanceDeferred.await(),
                    googleNewsDeferred.await(),
                    yahooDeferred.await()
                )
            }

            // Upgrade company name using Google Finance's authoritative NSE/BSE quote title if needed
            val effectiveCompanyName = initialCompanyName.ifBlank {
                googleFinanceResult.resolvedCompanyName
            }

            // If we didn't have a company name beforehand, run Google News RSS now with the official Indian company name
            val googleNewsResult = initialGoogleNewsResult
                ?: fetchRecentGoogleNewsSafely(cleanTicker, effectiveCompanyName, clockMillis())

            val anyRequestSucceeded =
                googleFinanceResult.succeeded || googleNewsResult.succeeded || yahooResult.succeeded
            val lastError = googleFinanceResult.error ?: googleNewsResult.error ?: yahooResult.error

            val combined = buildList {
                addAll(googleFinanceResult.items)
                addAll(googleNewsResult.items)
                addAll(yahooResult.items)
            }

            // STRICT STOCK-SPECIFIC RELEVANCE FILTER:
            // Eliminates Google Finance's page-wide "Today's financial news" (US/global sidebar),
            // Yahoo Finance's global trending news fallback, and any unrelated articles.
            val relevantOnly = combined.filter { item ->
                isHeadlineRelevantToStock(
                    headlineTitle = item.title,
                    ticker = cleanTicker,
                    companyName = effectiveCompanyName
                )
            }

            val freshNow = clockMillis()
            val selectedHeadlines = selectFreshestHeadlines(
                items = relevantOnly,
                nowMillis = freshNow
            )

            val resultState = when {
                selectedHeadlines.isNotEmpty() -> {
                    val summary = NewsSentimentAnalyzer.aggregate(
                        symbol = cleanTicker,
                        companyName = effectiveCompanyName.ifBlank { cleanTicker },
                        rawHeadlines = selectedHeadlines,
                        nowMillis = freshNow
                    )
                    NewsSentimentUiState.Success(summary)
                }
                anyRequestSucceeded -> {
                    NewsSentimentUiState.Empty(
                        "No recent stock-specific news found for ${effectiveCompanyName.ifBlank { cleanTicker }} ($cleanTicker)."
                    )
                }
                else -> {
                    val errText = lastError?.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Unable to load live market headlines. Check network connection."
                    NewsSentimentUiState.Error(errText)
                }
            }

            if (resultState is NewsSentimentUiState.Success || resultState is NewsSentimentUiState.Empty) {
                cache[cleanTicker] = CachedSentiment(
                    state = resultState,
                    fetchedAtMillis = freshNow,
                    hadCompanyName = effectiveCompanyName.isNotBlank()
                )
            }
            resultState
        }
    }

    private fun resolveInitialCompanyName(ticker: String, providedName: String): String {
        val cleaned = providedName.trim()
        if (cleaned.isNotBlank() &&
            !cleaned.equals(ticker, ignoreCase = true) &&
            !cleaned.equals("$ticker.NS", ignoreCase = true) &&
            !cleaned.equals("$ticker.BO", ignoreCase = true)
        ) {
            return cleaned
        }
        val fromUniverse = MarketUniverse.stocks.firstOrNull {
            it.ticker.equals(ticker, ignoreCase = true) ||
                normalizeTicker(it.symbol).equals(ticker, ignoreCase = true)
        }?.companyName.orEmpty()
        return fromUniverse.trim()
    }

    private fun fetchGoogleFinanceSafely(ticker: String, nowMillis: Long): FeedFetchResult {
        var succeeded = false
        var lastError: Throwable? = null
        var extractedCompanyName = ""
        val exchanges = listOf("NSE", "BOM")

        for (exchange in exchanges) {
            try {
                val url = "https://www.google.com/finance/quote/$ticker:$exchange?hl=en"
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", BROWSER_USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-IN,en-US;q=0.9,en;q=0.8")
                    .header("Cookie", GOOGLE_CONSENT_COOKIE)
                    .header("Cache-Control", "no-cache, no-store, max-age=0")
                    .get()
                    .build()

                rssHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastError = IllegalStateException("Google Finance HTTP ${response.code}")
                    } else {
                        succeeded = true
                        val html = response.body?.string().orEmpty()
                        if (extractedCompanyName.isBlank()) {
                            extractedCompanyName = extractGoogleFinanceCompanyName(html)
                        }
                        val parsed = parseGoogleFinanceNewsHtml(html, nowMillis)
                        if (parsed.isNotEmpty()) {
                            return FeedFetchResult(
                                items = parsed,
                                succeeded = true,
                                resolvedCompanyName = extractedCompanyName
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        return FeedFetchResult(
            items = emptyList(),
            succeeded = succeeded,
            error = lastError,
            resolvedCompanyName = extractedCompanyName
        )
    }

    internal fun extractGoogleFinanceCompanyName(html: String): String {
        if (html.isBlank()) return ""
        val match = GF_COMPANY_NAME_REGEX.find(html) ?: return ""
        val candidate = stripHtmlTags(match.groupValues[1])
        return if (candidate.length in 3..90 && !candidate.contains("Google Finance", ignoreCase = true)) {
            candidate
        } else {
            ""
        }
    }

    private fun fetchRecentGoogleNewsSafely(
        ticker: String,
        companyName: String,
        nowMillis: Long
    ): FeedFetchResult {
        var succeeded = false
        var lastError: Throwable? = null
        val collected = mutableListOf<RawNewsHeadline>()

        // Always start with strict 7-day window so Google News returns live/recent news rather than old archives.
        val windows = listOf("7d", "30d")
        for (window in windows) {
            try {
                val items = fetchGoogleNewsRss(ticker, companyName, recencyWindow = window)
                succeeded = true
                collected.addAll(items)
                val relevantRecentCount = collected.count {
                    isWithinWindow(it.publishedAtMillis, nowMillis, RECENT_7D_MS) &&
                        isHeadlineRelevantToStock(it.title, ticker, companyName)
                }
                if (relevantRecentCount >= 3) {
                    break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        return FeedFetchResult(items = collected, succeeded = succeeded, error = lastError)
    }

    private suspend fun fetchYahooNewsSafely(ticker: String): FeedFetchResult {
        val collected = mutableListOf<RawNewsHeadline>()
        var succeeded = false
        var lastError: Throwable? = null
        val expectedIndianTickers = setOf("$ticker.NS", "$ticker.BO")

        val yahooQueries = listOf("$ticker.NS", "$ticker.BO")
        for (q in yahooQueries) {
            try {
                val response = try {
                    primaryYahooApi.searchSymbols(query = q, quotesCount = 0, newsCount = 12)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    fallbackYahooApi.searchSymbols(query = q, quotesCount = 0, newsCount = 12)
                }
                succeeded = true
                val yahooItems = response.news.orEmpty().mapNotNull { item ->
                    val title = item.title?.trim().orEmpty()
                    if (title.isBlank()) return@mapNotNull null

                    // If Yahoo provides relatedTickers, reject any item not tagged to this Indian NSE/BSE stock
                    val related = item.relatedTickers.orEmpty()
                        .map { it.trim().uppercase(Locale.US) }
                        .filter { it.isNotBlank() }
                    if (related.isNotEmpty() && related.none { it in expectedIndianTickers }) {
                        return@mapNotNull null
                    }

                    val pubTimeSec = item.providerPublishTime ?: 0L
                    val pubMs = if (pubTimeSec > 0L) pubTimeSec * 1000L else 0L
                    RawNewsHeadline(
                        id = item.uuid?.ifBlank { title.hashCode().toString() } ?: title.hashCode().toString(),
                        title = title,
                        publisher = item.publisher?.trim().orEmpty().ifBlank { "Yahoo Finance" },
                        link = item.link?.trim().orEmpty(),
                        publishedAtMillis = pubMs,
                        sourceFeed = "Yahoo Finance"
                    )
                }
                collected.addAll(yahooItems)
                if (collected.size >= 6) break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        return FeedFetchResult(items = collected, succeeded = succeeded, error = lastError)
    }

    private fun fetchGoogleNewsRss(
        ticker: String,
        companyName: String,
        recencyWindow: String = "7d"
    ): List<RawNewsHeadline> {
        val cleanCompany = stripCorporateSuffixes(companyName)
        val isTickerUnambiguous = ticker.length >= 5 && ticker.lowercase(Locale.US) !in AMBIGUOUS_TICKERS

        val queryText = when {
            cleanCompany.isNotBlank() && !cleanCompany.equals(ticker, ignoreCase = true) && isTickerUnambiguous ->
                "(\"$cleanCompany\" OR \"$ticker\") (share OR stock OR NSE OR BSE OR results OR profit OR order) when:$recencyWindow"
            cleanCompany.isNotBlank() && !cleanCompany.equals(ticker, ignoreCase = true) ->
                "\"$cleanCompany\" (share OR stock OR NSE OR BSE OR results OR profit OR order OR India) when:$recencyWindow"
            else ->
                "\"$ticker\" (NSE OR BSE OR \"share price\" OR stock India) when:$recencyWindow"
        }
        val encoded = URLEncoder.encode(queryText, Charsets.UTF_8.name())
        val url = "https://news.google.com/rss/search?q=$encoded&hl=en-IN&gl=IN&ceid=IN:en"
        val request = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-cache, no-store, max-age=0")
            .get()
            .build()
        rssHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Google News HTTP ${response.code}")
            }
            val xml = response.body?.string().orEmpty()
            if (xml.isBlank()) return emptyList()
            return parseGoogleNewsRssXml(xml)
        }
    }

    /**
     * Strictly verifies that [headlineTitle] genuinely pertains to the requested Indian NSE/BSE stock
     * ([ticker] / [companyName]), rejecting global/US market sidebar news, generic Nifty/Sensex wrapups,
     * and unrelated companies sharing ambiguous short words.
     */
    internal fun isHeadlineRelevantToStock(
        headlineTitle: String,
        ticker: String,
        companyName: String
    ): Boolean {
        val rawTitle = headlineTitle.trim()
        if (rawTitle.length < 10) return false
        val cleanTicker = normalizeTicker(ticker)
        if (cleanTicker.isBlank()) return false

        val lowerTitle = rawTitle.lowercase(Locale.US)
        val normalizedTitle = normalizeForPhraseMatch(rawTitle)
        val cleanCompany = stripCorporateSuffixes(companyName)
        val normalizedCompany = normalizeForPhraseMatch(cleanCompany)

        // Reject headlines explicitly tagged to foreign stock exchanges (NYSE/NASDAQ/LSE/ASX/TSX)
        // unless they also explicitly reference Indian exchanges (NSE/BSE) or the full Indian company name.
        val hasForeignExchangeTag = FOREIGN_EXCHANGE_TAG_REGEX.containsMatchIn(rawTitle)
        val hasIndianExchangeTag = INDIAN_EXCHANGE_CONTEXT_REGEX.containsMatchIn(lowerTitle)
        if (hasForeignExchangeTag && !hasIndianExchangeTag) {
            return false
        }

        // Prevent sister ADAG/Reliance group companies (Reliance Power, Reliance Infra, etc.)
        // from matching Reliance Industries (NSE: RELIANCE) unless Reliance Industries is explicitly named.
        if (cleanTicker == "RELIANCE" &&
            OTHER_RELIANCE_REGEX.containsMatchIn(lowerTitle) &&
            !containsWholePhrase(normalizedTitle, "reliance industries")
        ) {
            return false
        }

        // 1. Check curated Indian stock aliases (e.g. SBIN -> "sbi" / "state bank of india", LT -> "l&t" / "larsen & toubro")
        val curatedAliases = INDIAN_TICKER_ALIASES[cleanTicker].orEmpty()
        for (alias in curatedAliases) {
            if (containsWholePhrase(normalizedTitle, normalizeForPhraseMatch(alias))) {
                return true
            }
        }

        // 2. Full cleaned company name match (e.g., "Reliance Industries", "Man Industries", "Bharat Electronics")
        if (normalizedCompany.length >= 4 && normalizedCompany !in GENERIC_SINGLE_WORDS) {
            if (containsWholePhrase(normalizedTitle, normalizedCompany)) {
                return true
            }
        }

        // 3. Distinctive 2-word brand prefix match (e.g., "Tata Consultancy", "Dixon Technologies", "Uno Minda")
        val companyWords = normalizedCompany.split(' ').filter { it.isNotBlank() && it !in STOP_WORDS }
        if (companyWords.size >= 2) {
            val twoWordPrefix = "${companyWords[0]} ${companyWords[1]}"
            if (twoWordPrefix.length >= 6 &&
                !(companyWords[0] in GENERIC_SINGLE_WORDS && companyWords[1] in GENERIC_SINGLE_WORDS) &&
                containsWholePhrase(normalizedTitle, twoWordPrefix)
            ) {
                return true
            }
        }

        // 4. Single distinctive brand word (e.g. "Reliance", "Infosys", "Wipro", "Polycab", "Zomato", "Pidilite")
        //    Excludes multi-company Indian conglomerates (Tata, Adani, Bajaj, Birla, Mahindra, HDFC, ICICI, etc.)
        //    and all common English / generic financial words so sister companies never cross-contaminate.
        val primaryBrand = companyWords.firstOrNull().orEmpty()
        if (primaryBrand.length >= 6 &&
            primaryBrand !in GENERIC_SINGLE_WORDS &&
            primaryBrand !in CONGLOMERATE_PREFIXES &&
            primaryBrand !in AMBIGUOUS_TICKERS &&
            containsWholePhrase(normalizedTitle, primaryBrand)
        ) {
            // Avoid matching "Reliance Power" / "Reliance Infra" onto Reliance Industries
            if (primaryBrand == "reliance" && normalizedCompany.contains("industries")) {
                val isOtherReliance = OTHER_RELIANCE_REGEX.containsMatchIn(lowerTitle)
                if (!isOtherReliance) return true
            } else {
                return true
            }
        }

        // 5. Exact ticker match with ambiguity guards
        val lowerTicker = cleanTicker.lowercase(Locale.US)
        val isAmbiguous = lowerTicker in AMBIGUOUS_TICKERS || cleanTicker.length <= 3
        if (!isAmbiguous) {
            // Long, unambiguous NSE/BSE ticker (e.g. RELIANCE, HDFCBANK, MANINDS, POLYCAB, INFY, CDSL, ZOMATO, IRCTC)
            if (containsWholePhrase(normalizedTitle, lowerTicker)) {
                return true
            }
        } else {
            // Short or English-word ticker (e.g. BEL, TCS, HAL, ITC, TRENT, OIL, IDEA, STAR):
            // Must appear in UPPERCASE as an exact standalone token in the raw title
            val exactUpperRegex = Regex("""(?<![A-Za-z0-9])${Regex.escape(cleanTicker)}(?![A-Za-z0-9])""")
            if (exactUpperRegex.containsMatchIn(rawTitle)) {
                val needsIndianMarketContext = lowerTicker in ULTRA_AMBIGUOUS_TICKERS
                if (!needsIndianMarketContext || hasIndianExchangeTag || INDIAN_STOCK_CONTEXT_REGEX.containsMatchIn(lowerTitle)) {
                    // Reject if headline is clearly about US/global macro markets without Indian stock context
                    if (!FOREIGN_MACRO_ONLY_REGEX.containsMatchIn(lowerTitle) || hasIndianExchangeTag) {
                        return true
                    }
                }
            }
        }

        return false
    }

    /**
     * Extracts live stock-specific news items directly from a Google Finance quote HTML page.
     * Supports both server-rendered Google Finance news cards and embedded AF_initDataCallback JSON payloads.
     */
    internal fun parseGoogleFinanceNewsHtml(
        html: String,
        nowMillis: Long = clockMillis()
    ): List<RawNewsHeadline> {
        if (html.isBlank()) return emptyList()
        val trimmed = html.trimStart()
        // Skip RSS/XML payloads cleanly when a shared HTTP mock or redirect returns XML
        if (trimmed.startsWith("<?xml", ignoreCase = true) || trimmed.startsWith("<rss", ignoreCase = true)) {
            return emptyList()
        }

        val results = mutableListOf<RawNewsHeadline>()

        // 1. Parse server-rendered Google Finance HTML news cards (<a href="https://...">...</a>)
        for (match in ANCHOR_BLOCK_REGEX.findAll(html)) {
            val href = decodeHtmlEntities(match.groupValues[1].trim())
            if (!isExternalNewsUrl(href)) continue
            val innerHtml = match.groupValues[2]

            val titleMatch = GF_TITLE_CLASS_REGEX.find(innerHtml)
            val publisherMatch = GF_PUBLISHER_CLASS_REGEX.find(innerHtml)
            val timeMatch = GF_TIME_CLASS_REGEX.find(innerHtml)

            if (titleMatch != null) {
                val title = stripHtmlTags(titleMatch.groupValues[1])
                if (title.length >= 16) {
                    val publisher = publisherMatch?.let { stripHtmlTags(it.groupValues[1]) }
                        .orEmpty()
                        .ifBlank { extractHostLabel(href) }
                    val timeText = timeMatch?.let { stripHtmlTags(it.groupValues[1]) }.orEmpty()
                    val pubMs = parseGoogleFinanceTimeMillis(timeText, nowMillis)
                    results.add(
                        RawNewsHeadline(
                            id = "gf_${title.hashCode()}",
                            title = title,
                            publisher = publisher,
                            link = href,
                            publishedAtMillis = pubMs,
                            sourceFeed = "Google Finance"
                        )
                    )
                }
                continue
            }

            // Fallback DOM heuristic if Google Finance rotates CSS class names
            val textChunks = innerHtml
                .split(TAG_SPLIT_REGEX)
                .map { decodeHtmlEntities(it).replace(WHITESPACE_REGEX, " ").trim() }
                .filter { it.isNotBlank() }

            if (textChunks.size >= 2) {
                val timeIdx = textChunks.indexOfFirst { looksLikeRelativeOrShortDate(it) }
                if (timeIdx >= 0) {
                    val timeText = textChunks[timeIdx]
                    val pubMs = parseGoogleFinanceTimeMillis(timeText, nowMillis)
                    val headlineCandidate = textChunks
                        .filterIndexed { idx, s -> idx != timeIdx && s.length >= 24 && s.contains(' ') }
                        .maxByOrNull { it.length }
                    val publisherCandidate = textChunks
                        .firstOrNull { it != timeText && it != headlineCandidate && it.length in 2..48 }
                    if (headlineCandidate != null && pubMs > 0L) {
                        results.add(
                            RawNewsHeadline(
                                id = "gf_${headlineCandidate.hashCode()}",
                                title = headlineCandidate,
                                publisher = publisherCandidate?.ifBlank { extractHostLabel(href) }
                                    ?: extractHostLabel(href),
                                link = href,
                                publishedAtMillis = pubMs,
                                sourceFeed = "Google Finance"
                            )
                        )
                    }
                }
            }
        }

        // 2. Parse embedded AF_initDataCallback JSON arrays for structured news tuples with exact Unix timestamps
        for (scriptMatch in AF_CALLBACK_DATA_REGEX.findAll(html)) {
            val jsonPayload = scriptMatch.groupValues[1].trim()
            if (!jsonPayload.startsWith("[")) continue
            if (!jsonPayload.contains("http://") && !jsonPayload.contains("https://")) continue
            try {
                val rootArray = JSONArray(jsonPayload)
                extractNewsFromJsonArray(rootArray, nowMillis, results, depth = 0)
            } catch (_: Exception) {
            }
        }

        return results
    }

    private fun extractNewsFromJsonArray(
        array: JSONArray,
        nowMillis: Long,
        out: MutableList<RawNewsHeadline>,
        depth: Int
    ) {
        if (depth > 8 || out.size >= 40) return

        var urlCandidate: String? = null
        var titleCandidate: String? = null
        var publisherCandidate: String? = null
        var timestampMillis = 0L

        val len = array.length()
        for (i in 0 until len) {
            val elem = array.opt(i)
            when (elem) {
                is String -> {
                    val s = decodeHtmlEntities(elem).trim()
                    when {
                        urlCandidate == null && isExternalNewsUrl(s) -> urlCandidate = s
                        timestampMillis == 0L && looksLikeRelativeOrShortDate(s) -> {
                            timestampMillis = parseGoogleFinanceTimeMillis(s, nowMillis)
                        }
                        s.length in 24..240 && s.contains(' ') && !s.startsWith("http") -> {
                            if (titleCandidate == null || s.length > titleCandidate.length) {
                                titleCandidate = s
                            }
                        }
                        s.length in 2..48 && !s.startsWith("http") && !s.startsWith("/") &&
                            s.any { it.isLetter() } -> {
                            if (publisherCandidate == null && !s.equals("NSE", ignoreCase = true) &&
                                !s.equals("BSE", ignoreCase = true) && !s.equals("BOM", ignoreCase = true)
                            ) {
                                publisherCandidate = s
                            }
                        }
                    }
                }
                is Number -> {
                    if (timestampMillis == 0L) {
                        val candidateMs = coerceEpochMillis(elem.toLong())
                        if (candidateMs > 0L) timestampMillis = candidateMs
                    }
                }
                is JSONArray -> {
                    if (timestampMillis == 0L && elem.length() in 1..2) {
                        val firstNum = elem.opt(0)
                        if (firstNum is Number) {
                            val candidateMs = coerceEpochMillis(firstNum.toLong())
                            if (candidateMs > 0L) timestampMillis = candidateMs
                        }
                    }
                    extractNewsFromJsonArray(elem, nowMillis, out, depth + 1)
                }
            }
        }

        if (urlCandidate != null && titleCandidate != null && timestampMillis > 0L) {
            val cleanTitle = titleCandidate.replace(WHITESPACE_REGEX, " ").trim()
            val cleanPublisher = publisherCandidate?.takeIf { !it.equals(cleanTitle, ignoreCase = true) }
                ?: extractHostLabel(urlCandidate)
            out.add(
                RawNewsHeadline(
                    id = "gf_${cleanTitle.hashCode()}",
                    title = cleanTitle,
                    publisher = cleanPublisher,
                    link = urlCandidate,
                    publishedAtMillis = timestampMillis,
                    sourceFeed = "Google Finance"
                )
            )
        }
    }

    internal fun parseGoogleFinanceTimeMillis(rawTime: String, nowMillis: Long = clockMillis()): Long {
        val text = rawTime.trim().lowercase(Locale.US)
        if (text.isBlank()) return 0L

        if (text == "just now" || text == "live" || text == "now" || text.contains("seconds ago") || text.contains("sec ago")) {
            return (nowMillis - 60_000L).coerceAtLeast(1L)
        }
        if (text == "yesterday" || text.startsWith("yesterday")) {
            return (nowMillis - DAY_MS).coerceAtLeast(1L)
        }

        val relMatch = RELATIVE_TIME_REGEX.find(text)
        if (relMatch != null) {
            val amount = relMatch.groupValues[1].toLongOrNull() ?: return 0L
            val unit = relMatch.groupValues[2]
            val deltaMs = when {
                unit.startsWith("min") || unit == "m" -> amount * 60_000L
                unit.startsWith("h") -> amount * 3_600_000L
                unit.startsWith("d") -> amount * DAY_MS
                unit.startsWith("w") -> amount * 7L * DAY_MS
                unit.startsWith("mo") -> amount * 30L * DAY_MS
                unit.startsWith("y") -> amount * 365L * DAY_MS
                else -> 0L
            }
            if (deltaMs > 0L) return (nowMillis - deltaMs).coerceAtLeast(1L)
        }

        val fullPatterns = listOf("MMM d, yyyy", "d MMM yyyy", "yyyy-MM-dd")
        for (pattern in fullPatterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("Asia/Kolkata")
                    isLenient = false
                }
                val parsed = fmt.parse(rawTime.trim())
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }

        val shortPatterns = listOf("MMM d", "d MMM")
        val calNow = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply { timeInMillis = nowMillis }
        val currentYear = calNow.get(Calendar.YEAR)
        for (pattern in shortPatterns) {
            try {
                val fmt = SimpleDateFormat("$pattern yyyy", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("Asia/Kolkata")
                    isLenient = false
                }
                val parsed = fmt.parse("${rawTime.trim()} $currentYear")
                if (parsed != null) {
                    val time = parsed.time
                    return if (time > nowMillis + DAY_MS) {
                        fmt.parse("${rawTime.trim()} ${currentYear - 1}")?.time ?: time
                    } else {
                        time
                    }
                }
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    internal fun parseGoogleNewsRssXml(xml: String): List<RawNewsHeadline> {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        val results = mutableListOf<RawNewsHeadline>()
        var inItem = false
        var title = ""
        var link = ""
        var pubDate = ""
        var source = ""
        var currentTag = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name?.lowercase(Locale.US).orEmpty()
                    currentTag = tag
                    if (tag == "item") {
                        inItem = true
                        title = ""
                        link = ""
                        pubDate = ""
                        source = ""
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inItem) {
                        val txt = parser.text.orEmpty()
                        when (currentTag) {
                            "title" -> title += txt
                            "link" -> link += txt
                            "pubdate" -> pubDate += txt
                            "source" -> source += txt
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name?.lowercase(Locale.US).orEmpty()
                    if (tag == "item" && inItem) {
                        inItem = false
                        val cleanRawTitle = decodeHtmlEntities(title.trim())
                        if (cleanRawTitle.isNotBlank()) {
                            val (cleanTitle, extractedSource) = splitHeadlineAndSource(cleanRawTitle, source.trim())
                            results.add(
                                RawNewsHeadline(
                                    id = "gn_${cleanTitle.hashCode()}",
                                    title = cleanTitle,
                                    publisher = extractedSource.ifBlank { "Google News" },
                                    link = link.trim(),
                                    publishedAtMillis = parseRssDateMillis(pubDate.trim()),
                                    sourceFeed = "Google News"
                                )
                            )
                        }
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        return results
    }

    /**
     * Filters out stale/archival articles, keeps the freshest timestamp on duplicates,
     * and applies Google Finance-style recency windowing so live/recent stories always dominate.
     */
    internal fun selectFreshestHeadlines(
        items: List<RawNewsHeadline>,
        nowMillis: Long = clockMillis()
    ): List<RawNewsHeadline> {
        if (items.isEmpty()) return emptyList()

        // 1. Drop invalid future timestamps and ancient (> 60 days) headlines
        val nonStale = items.filter { item ->
            val ts = item.publishedAtMillis
            if (ts <= 0L) {
                true
            } else {
                ts <= nowMillis + DAY_MS && (nowMillis - ts) <= MAX_NEWS_AGE_MS
            }
        }
        if (nonStale.isEmpty()) return emptyList()

        val hasDated = nonStale.any { it.publishedAtMillis > 0L }
        val datedPreferred = if (hasDated) nonStale.filter { it.publishedAtMillis > 0L } else nonStale

        // 2. Sort newest-first BEFORE deduplicating so the freshest/Google Finance entry wins
        val sorted = datedPreferred.sortedWith(
            compareByDescending<RawNewsHeadline> { it.publishedAtMillis }
                .thenBy { sourcePriorityRank(it.sourceFeed) }
        )

        val deduped = deduplicateHeadlines(sorted)

        // 3. Adaptive recency window: avoid mixing month-old items underneath breaking/recent headlines
        val within7d = deduped.filter { isWithinWindow(it.publishedAtMillis, nowMillis, RECENT_7D_MS) }
        val within14d = deduped.filter { isWithinWindow(it.publishedAtMillis, nowMillis, RECENT_14D_MS) }
        val within30d = deduped.filter { isWithinWindow(it.publishedAtMillis, nowMillis, RECENT_30D_MS) }

        val windowed = when {
            within7d.size >= 5 -> within14d
            within14d.size >= 3 -> within30d
            else -> deduped
        }

        return windowed.take(15)
    }

    private fun stripCorporateSuffixes(companyName: String): String {
        if (companyName.isBlank()) return ""
        return companyName
            .replace(Regex("""\(india\)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b(limited|ltd\.?|pvt\.?|private|corporation|corp\.?|incorporated|inc\.?|plc)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun normalizeForPhraseMatch(text: String): String {
        return text
            .lowercase(Locale.US)
            .replace("&", " and ")
            .replace("'", "")
            .replace("’", "")
            .replace(NON_ALNUM_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun containsWholePhrase(normalizedHaystack: String, normalizedNeedle: String): Boolean {
        if (normalizedNeedle.isBlank() || normalizedHaystack.isBlank()) return false
        return " $normalizedHaystack ".contains(" $normalizedNeedle ")
    }

    private fun isWithinWindow(publishedAtMillis: Long, nowMillis: Long, windowMs: Long): Boolean {
        if (publishedAtMillis <= 0L) return false
        val age = nowMillis - publishedAtMillis
        return age in -DAY_MS..windowMs
    }

    private fun sourcePriorityRank(sourceFeed: String): Int = when (sourceFeed) {
        "Google Finance" -> 0
        "Google News" -> 1
        "Yahoo Finance" -> 2
        else -> 3
    }

    private fun splitHeadlineAndSource(rawTitle: String, explicitSource: String): Pair<String, String> {
        val idx = rawTitle.lastIndexOf(" - ")
        if (idx > 12) {
            val suffix = rawTitle.substring(idx + 3).trim()
            val head = rawTitle.substring(0, idx).trim()
            if (suffix.length in 2..45 && head.isNotBlank()) {
                return head to (explicitSource.ifBlank { suffix })
            }
        }
        return rawTitle to explicitSource
    }

    private fun parseRssDateMillis(rawDate: String): Long {
        if (rawDate.isBlank()) return 0L
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss z",
            "dd MMM yyyy HH:mm:ss Z"
        )
        for (pattern in patterns) {
            try {
                val parsed = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
                }.parse(rawDate)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    private fun deduplicateHeadlines(items: List<RawNewsHeadline>): List<RawNewsHeadline> {
        val seenKeys = HashSet<String>(items.size)
        val seenTokenSets = mutableListOf<Set<String>>()
        val out = mutableListOf<RawNewsHeadline>()

        for (item in items) {
            val normalized = item.title
                .lowercase(Locale.US)
                .replace(NON_ALNUM_REGEX, " ")
                .replace(WHITESPACE_REGEX, " ")
                .trim()
            val key = normalized.take(72)
            if (key.isBlank() || !seenKeys.add(key)) continue

            val tokens = normalized.split(' ').filter { it.length >= 3 }.toSet()
            val isNearDuplicate = tokens.size >= 4 && seenTokenSets.any { existing ->
                val overlap = tokens.intersect(existing).size
                val denom = minOf(tokens.size, existing.size).coerceAtLeast(1)
                overlap.toDouble() / denom.toDouble() >= 0.80
            }
            if (!isNearDuplicate) {
                if (tokens.size >= 4) seenTokenSets.add(tokens)
                out.add(item)
            }
        }
        return out
    }

    private fun coerceEpochMillis(raw: Long): Long {
        return when {
            raw in 1_600_000_000L..2_200_000_000L -> raw * 1000L
            raw in 1_600_000_000_000L..2_200_000_000_000L -> raw
            else -> 0L
        }
    }

    private fun isExternalNewsUrl(url: String): Boolean {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val lower = url.lowercase(Locale.US)
        if (lower.contains("google.com/finance") ||
            lower.contains("accounts.google.com") ||
            lower.contains("policies.google.com") ||
            lower.contains("support.google.com") ||
            lower.contains("gstatic.com") ||
            lower.contains("googleusercontent.com") ||
            lower.contains("googleapis.com") ||
            lower.contains("youtube.com/watch")
        ) {
            return false
        }
        return !lower.endsWith(".png") && !lower.endsWith(".jpg") &&
            !lower.endsWith(".jpeg") && !lower.endsWith(".webp") && !lower.endsWith(".svg")
    }

    private fun looksLikeRelativeOrShortDate(text: String): Boolean {
        val lower = text.trim().lowercase(Locale.US)
        if (lower.length > 28) return false
        return lower == "just now" ||
            lower == "yesterday" ||
            RELATIVE_TIME_REGEX.containsMatchIn(lower) ||
            SHORT_DATE_REGEX.matches(text.trim())
    }

    private fun extractHostLabel(url: String): String {
        val host = url.substringAfter("://", "")
            .substringBefore("/")
            .removePrefix("www.")
            .removePrefix("m.")
        return host.substringBefore('.').replaceFirstChar { it.uppercase(Locale.US) }.ifBlank { "Google Finance" }
    }

    private fun stripHtmlTags(raw: String): String {
        return decodeHtmlEntities(raw.replace(HTML_TAG_REGEX, " "))
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun decodeHtmlEntities(raw: String): String {
        if (!raw.contains('&')) return raw
        var decoded = raw
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&#8217;", "'")
            .replace("&#8216;", "'")
            .replace("&#8220;", "\"")
            .replace("&#8221;", "\"")
            .replace("&#8211;", "-")
            .replace("&#8212;", "-")
        decoded = NUMERIC_ENTITY_REGEX.replace(decoded) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 32..65535) code.toChar().toString() else m.value
        }
        decoded = HEX_ENTITY_REGEX.replace(decoded) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 32..65535) code.toChar().toString() else m.value
        }
        return decoded
    }

    private fun normalizeTicker(symbol: String): String {
        return symbol.trim()
            .uppercase(Locale.US)
            .removePrefix("NSE:")
            .removePrefix("BSE:")
            .removeSuffix(".NS")
            .removeSuffix(".BO")
            .trim()
    }

    companion object {
        private const val CACHE_TTL_MS = 90L * 1000L
        private const val DAY_MS = 24L * 3_600L * 1000L
        private const val RECENT_7D_MS = 7L * DAY_MS
        private const val RECENT_14D_MS = 14L * DAY_MS
        private const val RECENT_30D_MS = 30L * DAY_MS
        private const val MAX_NEWS_AGE_MS = 60L * DAY_MS

        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
        private const val GOOGLE_CONSENT_COOKIE =
            "CONSENT=YES+cb.20230531-04-p0.en+FX+908; SOCS=CAESHAgBEhJnd3NfMjAyNDAxMTUtMF9SQzEaAmVuIAEaBgiA_LmuBg"

        private val STOP_WORDS = setOf("the", "of", "and", "in", "for", "co", "india")

        private val GENERIC_SINGLE_WORDS = setOf(
            "india", "indian", "bharat", "national", "global", "united", "standard", "general",
            "central", "state", "capital", "finance", "financial", "holding", "holdings",
            "industries", "industry", "enterprises", "enterprise", "services", "service",
            "systems", "solutions", "technologies", "technology", "power", "energy", "infra",
            "infrastructure", "steel", "pharma", "pharmaceuticals", "motors", "motor", "housing",
            "credit", "metals", "metal", "cement", "chemical", "chemicals", "agro", "solar",
            "green", "future", "first", "prime", "metro", "royal", "union", "south", "north",
            "east", "west", "bank", "banking", "insurance", "life", "home", "realty", "ventures",
            "projects", "engineering", "electronics", "electricals", "telecom", "communications",
            "media", "hotels", "foods", "consumer", "retail", "logistics", "shipping", "textiles",
            "sugars", "sugar", "papers", "paper", "cables", "pipes", "paints", "tyres", "auto",
            "automotive", "healthcare", "hospitals", "labs", "laboratories", "securities",
            "asset", "wealth", "investments", "investment", "trading", "exports", "international",
            "overseas", "universal", "continental", "oriental", "modern", "dynamic", "precision",
            "premier", "supreme", "sterling", "century", "phoenix", "prestige", "pioneer",
            "pacific", "atlantic", "horizon", "vertex", "zenith", "action", "active", "advance",
            "asian", "atlas", "aurora", "new", "man", "oil", "sun", "star", "time", "page",
            "idea", "rain", "gold", "silver", "delta", "alpha", "sigma", "force", "guard"
        )

        // Multi-company Indian conglomerates: never match the bare group word alone
        private val CONGLOMERATE_PREFIXES = setOf(
            "tata", "adani", "bajaj", "birla", "mahindra", "godrej", "jindal", "hdfc",
            "icici", "kotak", "apollo", "shree", "hero", "tvs", "larsen", "bharat",
            "hindustan", "indian", "state", "punjab", "canara", "sundaram", "cholamandalam",
            "muthoot", "manappuram", "piramal", "raymond", "vardhman", "kirloskar", "kalyani",
            "tube", "torrent", "trident", "emami", "dabur", "vedanta"
        )

        private val AMBIGUOUS_TICKERS = setOf(
            "idea", "page", "star", "time", "west", "cast", "gold", "just", "rain", "team",
            "trent", "union", "metro", "force", "guard", "power", "solar", "delta", "alpha",
            "sigma", "prime", "royal", "india", "bank", "cash", "bond", "rate", "news", "live",
            "best", "care", "fine", "good", "high", "home", "life", "line", "link", "make",
            "mind", "more", "next", "open", "pack", "park", "peak", "plan", "play", "plus",
            "port", "pure", "real", "rich", "rise", "road", "rock", "safe", "save", "show",
            "sign", "size", "soft", "spot", "step", "stop", "tech", "test", "true", "unit",
            "user", "view", "wave", "well", "wide", "wire", "wise", "work", "zone", "oil",
            "man", "can", "ace", "red", "bel", "hal", "itc", "sbi", "tcs", "bse", "mcx", "lt",
            "bombay", "indian", "bharat", "global", "orient", "energy", "future", "united",
            "action", "active", "sterling", "century", "phoenix", "trident", "torrent",
            "supreme", "prestige", "pioneer", "apollo", "asian", "atlas", "angel", "titans",
            "titan", "amber", "metro", "campus", "clean", "safari", "wonder", "relaxo"
        )

        private val ULTRA_AMBIGUOUS_TICKERS = setOf(
            "oil", "man", "can", "ace", "red", "idea", "star", "time", "page", "gold", "rain",
            "power", "solar", "india", "bank", "care", "fine", "home", "life", "next", "open",
            "plan", "play", "real", "safe", "show", "tech", "true", "unit", "view", "work",
            "zone", "best", "good", "high", "line", "link", "make", "more", "park", "peak",
            "plus", "port", "pure", "rich", "rise", "road", "rock", "save", "sign", "size",
            "soft", "spot", "step", "stop", "test", "user", "wave", "well", "wide", "wire",
            "wise", "force", "guard", "union", "prime", "royal", "just", "team", "cast", "west"
        )

        private val INDIAN_TICKER_ALIASES: Map<String, List<String>> = mapOf(
            "SBIN" to listOf("state bank of india", "sbi"),
            "LT" to listOf("larsen and toubro", "l and t"),
            "M&M" to listOf("mahindra and mahindra", "m and m"),
            "BHARTIARTL" to listOf("bharti airtel", "airtel"),
            "HINDUNILVR" to listOf("hindustan unilever", "hul"),
            "SUNPHARMA" to listOf("sun pharma", "sun pharmaceutical"),
            "BAJFINANCE" to listOf("bajaj finance"),
            "BAJAJFINSV" to listOf("bajaj finserv"),
            "BAJAJ-AUTO" to listOf("bajaj auto"),
            "TATACONSUM" to listOf("tata consumer"),
            "TATASTEEL" to listOf("tata steel"),
            "TATAMOTORS" to listOf("tata motors"),
            "TATAPOWER" to listOf("tata power"),
            "TCS" to listOf("tata consultancy services", "tata consultancy"),
            "KOTAKBANK" to listOf("kotak mahindra bank", "kotak bank"),
            "HDFCBANK" to listOf("hdfc bank"),
            "ICICIBANK" to listOf("icici bank"),
            "AXISBANK" to listOf("axis bank"),
            "INDUSINDBK" to listOf("indusind bank"),
            "MARUTI" to listOf("maruti suzuki"),
            "ASIANPAINT" to listOf("asian paints"),
            "ULTRACEMCO" to listOf("ultratech cement", "ultratech"),
            "ADANIENT" to listOf("adani enterprises"),
            "ADANIPORTS" to listOf("adani ports"),
            "POWERGRID" to listOf("power grid", "powergrid"),
            "COALINDIA" to listOf("coal india"),
            "DRREDDY" to listOf("dr reddy", "dr reddys"),
            "JSWSTEEL" to listOf("jsw steel"),
            "MOTHERSON" to listOf("samvardhana motherson", "motherson"),
            "PIDILITIND" to listOf("pidilite"),
            "EICHERMOT" to listOf("eicher motors"),
            "HEROMOTOCO" to listOf("hero motocorp"),
            "DIVISLAB" to listOf("divis lab", "divis laboratories"),
            "APOLLOHOSP" to listOf("apollo hospitals"),
            "TECHM" to listOf("tech mahindra"),
            "LTIM" to listOf("ltimindtree"),
            "DMART" to listOf("avenue supermarts", "dmart"),
            "HAL" to listOf("hindustan aeronautics"),
            "BEL" to listOf("bharat electronics"),
            "BHEL" to listOf("bharat heavy electricals"),
            "MAZDOCK" to listOf("mazagon dock"),
            "RVNL" to listOf("rail vikas nigam"),
            "IRFC" to listOf("indian railway finance"),
            "CDSL" to listOf("central depository services", "cdsl"),
            "DIXON" to listOf("dixon technologies", "dixon tech"),
            "UNOMINDA" to listOf("uno minda"),
            "MANINDS" to listOf("man industries"),
            "INFY" to listOf("infosys")
        )

        private val FOREIGN_EXCHANGE_TAG_REGEX = Regex(
            """\b(?:NYSE|NASDAQ|ASX|LSE|TSX|HKG|TYO|EPA|ETR|BIT|SWX)\s*:""",
            RegexOption.IGNORE_CASE
        )
        private val INDIAN_EXCHANGE_CONTEXT_REGEX = Regex(
            """\b(?:nse|bse|sensex|nifty|sebi|dalal street|rs\.?\s*\d|inr|₹|crore|crores|lakh|india)\b""",
            RegexOption.IGNORE_CASE
        )
        private val INDIAN_STOCK_CONTEXT_REGEX = Regex(
            """\b(?:share|shares|stock|stocks|q1|q2|q3|q4|profit|revenue|ebitda|dividend|order|target|brokerage|buy|sell|rally|rallies|surges|jumps|falls|drops|results|earnings|listing|ipo|ltd|limited)\b""",
            RegexOption.IGNORE_CASE
        )
        private val FOREIGN_MACRO_ONLY_REGEX = Regex(
            """\b(?:wall street|dow jones|s&p 500|nasdaq|federal reserve|fomc|u\.s\. stocks|us stocks|ftse 100|nikkei)\b""",
            RegexOption.IGNORE_CASE
        )
        private val OTHER_RELIANCE_REGEX = Regex(
            """\breliance\s+(?:power|infra|infrastructure|communications|capital|naval|home)\b""",
            RegexOption.IGNORE_CASE
        )

        private val GF_COMPANY_NAME_REGEX = Regex(
            """class="[^"]*\bzzDege\b[^"]*"[^>]*>(.*?)</div""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val ANCHOR_BLOCK_REGEX = Regex(
            """<a\b[^>]*href="(https?://[^"]+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val GF_TITLE_CLASS_REGEX = Regex(
            """class="[^"]*\bYfwt5\b[^"]*"[^>]*>(.*?)</div""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val GF_PUBLISHER_CLASS_REGEX = Regex(
            """class="[^"]*\bsfyJob\b[^"]*"[^>]*>(.*?)</div""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val GF_TIME_CLASS_REGEX = Regex(
            """class="[^"]*\bAdak\b[^"]*"[^>]*>(.*?)</div""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val AF_CALLBACK_DATA_REGEX = Regex(
            """AF_initDataCallback\(\{[^}]*?data\s*:\s*(\[[\s\S]*?])\s*(?:,\s*sideChannel|\}\))""",
            setOf(RegexOption.IGNORE_CASE)
        )
        private val RELATIVE_TIME_REGEX = Regex(
            """\b(\d+)\s*(minutes?|mins?|m|hours?|hrs?|h|days?|d|weeks?|w|months?|mos?|years?|yrs?)\s+ago\b""",
            RegexOption.IGNORE_CASE
        )
        private val SHORT_DATE_REGEX = Regex(
            """^(?:[A-Z][a-z]{2}\s+\d{1,2}(?:,\s*\d{4})?|\d{1,2}\s+[A-Z][a-z]{2}(?:\s+\d{4})?)$"""
        )
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val TAG_SPLIT_REGEX = Regex("<[^>]+>")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9 ]")
        private val NUMERIC_ENTITY_REGEX = Regex("&#(\\d+);")
        private val HEX_ENTITY_REGEX = Regex("&#x([0-9a-fA-F]+);", RegexOption.IGNORE_CASE)
    }
}
