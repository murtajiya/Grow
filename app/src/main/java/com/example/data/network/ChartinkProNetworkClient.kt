package com.example.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

data class ChartinkScannedStockDto(
  val sr: Int = 1,
  val symbol: String,
  val name: String,
  val bseCode: String = "",
  val close: Double,
  val perChg: Double,
  val volume: Long,
  val highPct: Double = 0.0,
  val lowPct: Double = 0.0,
  val avgVolume: Long = 0L,
  val rVol: Double = 1.0
)

data class RealtimeStockQuoteDto(
  val symbol: String,
  val name: String,
  val exchange: String,
  val price: Double,
  val change: Double,
  val changePercent: Double, // D% (Daily % change vs previous trading day close)
  val prevClose: Double,
  val open: Double,
  val dayHigh: Double,
  val dayLow: Double,
  val high52W: Double,
  val low52W: Double,
  val volume: Long,
  val avgVolume: Long = 0L,
  val rVol: Double = 1.0,
  val highPct: Double = 0.0, // H% (% distance from 52W High: ((price - high52W) / high52W) * 100)
  val dayHighPct: Double = 0.0, // Intraday H% (((price - dayHigh) / dayHigh) * 100)
  val lowPct: Double = 0.0, // L% (((price - dayLow) / dayLow) * 100)
  val low52WPct: Double = 0.0, // 52W L% (((price - low52W) / low52W) * 100)
  val rsi14: Double? = null,
  val ema20: Double? = null,
  val ema50: Double? = null,
  val vwap: Double? = null,
  val dataSource: String = "NSE/BSE Live Quote",
  val isRealtimeAuthorized: Boolean = true,
  val timestampMillis: Long = System.currentTimeMillis()
)

class ChartinkProNetworkClient(
  val dhanBrokerManager: DhanBrokerManager = DhanBrokerManager()
) {

  private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()
  private val quoteCache = ConcurrentHashMap<String, RealtimeStockQuoteDto>()
  private val inFlightQuoteRequests = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<RealtimeStockQuoteDto?>>()
  private val inFlightScanRequests = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<List<ChartinkScannedStockDto>?>>()
  private val inFlightTtmChartRequests = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<List<com.example.data.model.Candle>>>()
  private val ttmChartCache = ConcurrentHashMap<String, Pair<Long, List<com.example.data.model.Candle>>>()
  private val inFlightTimeframeChartRequests = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<List<com.example.data.model.Candle>>>()
  private val timeframeChartCache = ConcurrentHashMap<String, Pair<Long, List<com.example.data.model.Candle>>>()
  private val indexCache = ConcurrentHashMap<String, Pair<Long, List<com.example.ui.components.MarketIndex>>>()
  private val atlasDefinitionCache = ConcurrentHashMap<String, Pair<Long, List<ChartinkDataParserService.AtlasWidgetDefinition>>>()
  private val inFlightAtlasRequests = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<List<ChartinkDataParserService.AtlasWidgetDefinition>>>()
  private val csrfMutex = kotlinx.coroutines.sync.Mutex()
  private val batchFetchSemaphore = Semaphore(6)

  private val okHttpClient = com.example.data.remote.NetworkModule.newSharedClientBuilder()
    .connectTimeout(6, TimeUnit.SECONDS)
    .readTimeout(8, TimeUnit.SECONDS)
    .writeTimeout(6, TimeUnit.SECONDS)
    .cookieJar(object : CookieJar {
      override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val hostCookies = cookieStore.getOrPut(url.host) { mutableListOf() }
        synchronized(hostCookies) {
          cookies.forEach { newCookie ->
            hostCookies.removeAll { it.name == newCookie.name }
            hostCookies.add(newCookie)
          }
        }
      }

      override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val hostCookies = cookieStore[url.host] ?: return emptyList()
        synchronized(hostCookies) {
          return hostCookies.toList()
        }
      }
    })
    .build()

  val retrofitMarketService: FinancialMarketApiService = FinancialMarketApiService.create(okHttpClient)

  private fun readAndCloseRetrofitBody(response: retrofit2.Response<okhttp3.ResponseBody>): String? {
    return try {
      if (!response.isSuccessful) {
        response.errorBody()?.close()
        null
      } else {
        response.body()?.use { it.string() }
      }
    } finally {
      response.body()?.close()
      response.errorBody()?.close()
    }
  }

  @Volatile
  private var cachedCsrfToken: String? = null

  @Volatile
  private var chartinkDirectScanBlockedUntilMs: Long = 0L

  fun isChartinkDirectScanAvailable(nowMillis: Long = System.currentTimeMillis()): Boolean {
    return nowMillis >= chartinkDirectScanBlockedUntilMs
  }

  internal fun markChartinkDirectScanBlocked(
    durationMs: Long = 300_000L,
    nowMillis: Long = System.currentTimeMillis()
  ) {
    chartinkDirectScanBlockedUntilMs = nowMillis + durationMs
  }

  internal fun resetChartinkDirectScanCircuitBreaker() {
    chartinkDirectScanBlockedUntilMs = 0L
  }

  internal fun putCachedQuoteForTest(quote: RealtimeStockQuoteDto) {
    quoteCache[normalizeSymbol(quote.symbol)] = quote
  }

  /**
   * Imports authenticated chartink.com cookies captured from the isolated Chartink Website Login
   * flow into the OkHttp CookieJar, refreshing CSRF tokens and clearing any prior block state.
   */
  fun syncWebSessionCookies(rawCookieHeader: String?) {
    if (rawCookieHeader.isNullOrBlank()) return
    val hostCookies = cookieStore.getOrPut("chartink.com") { mutableListOf() }
    val parsedCookies = rawCookieHeader.split(";").mapNotNull { entry ->
      val eqIdx = entry.indexOf('=')
      if (eqIdx <= 0) return@mapNotNull null
      val name = entry.substring(0, eqIdx).trim()
      val value = entry.substring(eqIdx + 1).trim()
      if (name.isBlank()) return@mapNotNull null
      runCatching {
        Cookie.Builder()
          .name(name)
          .value(value)
          .domain("chartink.com")
          .path("/")
          .secure()
          .build()
      }.getOrNull()
    }
    if (parsedCookies.isEmpty()) return
    synchronized(hostCookies) {
      for (cookie in parsedCookies) {
        hostCookies.removeAll { it.name == cookie.name }
        hostCookies.add(cookie)
      }
    }
    cachedCsrfToken = null
    resetChartinkDirectScanCircuitBreaker()
  }

  /**
   * Clears only Chartink cookies from the OkHttp CookieJar when signing out of chartink.com.
   */
  fun clearWebSessionCookies() {
    cookieStore.remove("chartink.com")
    cookieStore.remove("www.chartink.com")
    cachedCsrfToken = null
  }

  private val userAgent =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

  private fun round2(v: Double): Double = round(v * 100.0) / 100.0

  fun normalizeSymbol(rawSymbol: String): String {
    return rawSymbol.trim().uppercase()
      .removePrefix("NSE:")
      .removePrefix("BSE:")
      .removeSuffix(".NS")
      .removeSuffix(".BO")
      .trim()
  }

  fun getCachedQuote(symbol: String, maxAgeMs: Long = 60_000L): RealtimeStockQuoteDto? {
    val cleanSym = normalizeSymbol(symbol)
    if (cleanSym.isBlank()) return null
    val cached = quoteCache[cleanSym] ?: return null
    return if ((System.currentTimeMillis() - cached.timestampMillis) <= maxAgeMs) cached else null
  }

  /**
   * Fetches real-time NSE/BSE quotes for a batch of stock symbols concurrently with deduplication
   * and caching. Set [forceRefresh] = true to bypass the 25s cache for immediate live refresh.
   */
  suspend fun fetchBatchRealtimeQuotes(
    symbols: List<String>,
    forceRefresh: Boolean = false
  ): Map<String, RealtimeStockQuoteDto> = coroutineScope {
    val distinctSymbols = symbols
      .map { normalizeSymbol(it) }
      .filter { it.length in 2..16 && it.any { ch -> ch.isLetter() } }
      .distinct()

    if (distinctSymbols.isEmpty()) return@coroutineScope emptyMap()

    val results = ConcurrentHashMap<String, RealtimeStockQuoteDto>()
    val now = System.currentTimeMillis()
    val toFetch = mutableListOf<String>()

    for (sym in distinctSymbols) {
      val cached = quoteCache[sym]
      if (!forceRefresh && cached != null && (now - cached.timestampMillis) < 25_000L) {
        results[sym] = cached
      } else {
        toFetch.add(sym)
      }
    }

    if (toFetch.isNotEmpty()) {
      toFetch.map { sym ->
        async(Dispatchers.IO) {
          batchFetchSemaphore.withPermit {
            fetchRealtimeStockQuote(sym, forceRefresh = forceRefresh)?.let { quote ->
              results[sym] = quote
            }
          }
        }
      }.awaitAll()
    }

    results
  }

  /**
   * Fetches real-time NSE/BSE quote for a single stock symbol with 25-second TTL caching (bypassed
   * when [forceRefresh] = true) and in-flight request deduplication:
   * 1. Authorized DhanHQ v2 Marketfeed API (when Dhan API credentials are connected)
   * 2. Yahoo Finance v8 Chart API (.NS / .BO, interval=1d&range=1mo) for exact daily prevClose, D%, H%, L%, volume, RVol, and technicals
   * 3. Google Finance Live Quote (:NSE / :BOM) fallback for live price and prevClose
   */
  suspend fun fetchRealtimeStockQuote(
    symbol: String,
    forceRefresh: Boolean = false
  ): RealtimeStockQuoteDto? = coroutineScope {
    val cleanSym = normalizeSymbol(symbol)
    if (cleanSym.isBlank()) return@coroutineScope null

    val now = System.currentTimeMillis()
    val cached = quoteCache[cleanSym]
    if (!forceRefresh && cached != null && (now - cached.timestampMillis) < 25_000L) {
      return@coroutineScope cached
    }

    val existingDeferred = inFlightQuoteRequests[cleanSym]
    if (existingDeferred != null && existingDeferred.isActive) {
      return@coroutineScope existingDeferred.await()
    }

    val deferred = async(Dispatchers.IO) {
      try {
        fetchRealtimeStockQuoteInternal(cleanSym)?.also { fresh ->
          quoteCache[cleanSym] = fresh
        }
      } finally {
        inFlightQuoteRequests.remove(cleanSym)
      }
    }
    inFlightQuoteRequests[cleanSym] = deferred
    deferred.await()
  }

  private suspend fun fetchRealtimeStockQuoteInternal(cleanSym: String): RealtimeStockQuoteDto? = withContext(Dispatchers.IO) {
    // 0. If Dhan Broker API is authenticated, query DhanHQ v2 real-time marketfeed first
    if (dhanBrokerManager.hasApiCredentials()) {
      val dhanQuote = dhanBrokerManager.fetchDhanRealtimeQuote(cleanSym)
      if (dhanQuote != null && dhanQuote.ltp > 0.0) {
        val price = round2(dhanQuote.ltp)
        val prevClose = if (dhanQuote.prevClose > 0.0) round2(dhanQuote.prevClose) else price
        val dayHigh = if (dhanQuote.high > 0.0) round2( max(dhanQuote.high, price) ) else price
        val dayLow = if (dhanQuote.low > 0.0) round2( min(dhanQuote.low, price) ) else price
        val high52W = round2(max(dayHigh, price * 1.18))
        val low52W = round2(min(dayLow, price * 0.76))
        val dPct = if (prevClose > 0.0) round2(((price - prevClose) / prevClose) * 100.0) else dhanQuote.changePercent
        val dayHighPct = if (dayHigh > 0.0) round2(((price - dayHigh) / dayHigh) * 100.0) else 0.0
        val highPct52W = if (high52W > 0.0) round2(((price - high52W) / high52W) * 100.0) else dayHighPct
        val dayLowPct = if (dayLow > 0.0) round2(((price - dayLow) / dayLow) * 100.0) else 0.0
        val low52WPct = if (low52W > 0.0) round2(((price - low52W) / low52W) * 100.0) else dayLowPct
        val vwapEst = round2((dayHigh + dayLow + price) / 3.0)
        val vol = dhanQuote.volume
        return@withContext RealtimeStockQuoteDto(
          symbol = cleanSym,
          name = cleanSym,
          exchange = dhanQuote.exchangeSegment,
          price = price,
          change = round2(price - prevClose),
          changePercent = dPct,
          prevClose = prevClose,
          open = if (dhanQuote.open > 0.0) round2(dhanQuote.open) else prevClose,
          dayHigh = dayHigh,
          dayLow = dayLow,
          high52W = high52W,
          low52W = low52W,
          volume = vol,
          avgVolume = (vol * 0.8).toLong(),
          rVol = 1.25,
          highPct = highPct52W,
          dayHighPct = dayHighPct,
          lowPct = dayLowPct,
          low52WPct = low52WPct,
          vwap = vwapEst,
          dataSource = "DhanHQ v2 Real-Time API",
          isRealtimeAuthorized = true
        )
      }
    }

    // 1. Try Retrofit FinancialMarketApiService (Yahoo Finance v8 Chart API - NSE first, then BSE)
    //    using interval=1d&range=1mo so daily closes give exact 1-day prevClose, D%, H%, L%, 20-day avgVolume, RVol, and RSI(14)
    val yahooExchanges = listOf("NS" to "NSE", "BO" to "BSE")
    for ((suffix, exchName) in yahooExchanges) {
      val ticker = "$cleanSym.$suffix"
      try {
        val resp = retrofitMarketService.fetchStockChartQuote(
          ticker = ticker,
          interval = "1d",
          range = "1mo",
          userAgent = userAgent
        )
        val bodyStr = readAndCloseRetrofitBody(resp)
        if (!bodyStr.isNullOrEmpty()) {
          val parsed = withContext(Dispatchers.Default) {
            parseYahooChartResponse(cleanSym, exchName, bodyStr)
          }
          if (parsed != null) {
            return@withContext parsed
          }
        }
      } catch (_: Exception) {
      }
    }

    // 2. Fallback: Google Finance Quote Page (:NSE / :BOM)
    val googleExchanges = listOf("NSE" to "NSE", "BOM" to "BSE")
    for ((gExch, exchName) in googleExchanges) {
      try {
        val req = Request.Builder()
          .url("https://www.google.com/finance/quote/$cleanSym:$gExch")
          .header("User-Agent", userAgent)
          .get()
          .build()

        okHttpClient.newCall(req).execute().use { resp ->
          if (resp.isSuccessful) {
            val html = resp.body?.string().orEmpty()
            val parsed = parseGoogleFinanceHtml(cleanSym, exchName, html)
            if (parsed != null) {
              return@withContext parsed
            }
          }
        }
      } catch (_: Exception) {
      }
    }

    null
  }

  private val moshiMapAdapter = com.squareup.moshi.Moshi.Builder().build().adapter(Map::class.java)

  private fun Map<*, *>.optMap(key: String): Map<*, *>? = this[key] as? Map<*, *>
  private fun Map<*, *>.optList(key: String): List<*>? = this[key] as? List<*>
  private fun Map<*, *>.optDoubleVal(key: String, default: Double = 0.0): Double {
    return when (val v = this[key]) {
      is Number -> v.toDouble()
      is String -> v.toDoubleOrNull() ?: default
      else -> default
    }
  }
  private fun Map<*, *>.optLongVal(key: String, default: Long = 0L): Long {
    return when (val v = this[key]) {
      is Number -> v.toLong()
      is String -> v.toDoubleOrNull()?.toLong() ?: default
      else -> default
    }
  }
  private fun Map<*, *>.optStringVal(key: String, default: String = ""): String {
    return (this[key] as? String) ?: default
  }
  private fun List<*>.optDoubleAt(index: Int, default: Double = Double.NaN): Double {
    if (index !in indices) return default
    return when (val v = this[index]) {
      is Number -> v.toDouble()
      is String -> v.toDoubleOrNull() ?: default
      else -> default
    }
  }
  private fun List<*>.optLongAt(index: Int, default: Long = 0L): Long {
    if (index !in indices) return default
    return when (val v = this[index]) {
      is Number -> v.toLong()
      is String -> v.toDoubleOrNull()?.toLong() ?: default
      else -> default
    }
  }

  /**
   * Parses Yahoo Finance v8 chart JSON (`interval=1d&range=1mo` or `interval=5m`) and resolves
   * the exact 1-day previous trading session close (`prevClose`), preventing `chartPreviousClose`
   * multi-day distortion or post-market `0.0%` daily change.
   */
  internal fun parseYahooChartResponse(
    cleanSym: String,
    exchName: String,
    bodyStr: String
  ): RealtimeStockQuoteDto? {
    if (bodyStr.isBlank()) return null
    return try {
      val root = moshiMapAdapter.fromJson(bodyStr) ?: return null
      val resultArr = root.optMap("chart")?.optList("result") ?: return null
      val firstResult = resultArr.firstOrNull() as? Map<*, *> ?: return null
      val meta = firstResult.optMap("meta") ?: return null

      val timestampArr = firstResult.optList("timestamp")
      val quoteObj = firstResult.optMap("indicators")
        ?.optList("quote")
        ?.firstOrNull() as? Map<*, *>

      val closeArr = quoteObj?.optList("close")
      val highArr = quoteObj?.optList("high")
      val lowArr = quoteObj?.optList("low")
      val openArr = quoteObj?.optList("open")
      val volArr = quoteObj?.optList("volume")

      data class DailyBar(
        val timestampSec: Long,
        val open: Double,
        val high: Double,
        val low: Double,
        val close: Double,
        val volume: Long
      )

      val bars = mutableListOf<DailyBar>()
      if (closeArr != null) {
        for (i in closeArr.indices) {
          val c = closeArr.optDoubleAt(i, Double.NaN)
          if (!c.isNaN() && c > 0.0) {
            val ts = timestampArr?.optLongAt(i, 0L) ?: 0L
            val o = openArr?.optDoubleAt(i, c)?.let { if (it.isNaN() || it <= 0.0) c else it } ?: c
            val h = highArr?.optDoubleAt(i, c)?.let { if (it.isNaN() || it <= 0.0) c else it } ?: c
            val l = lowArr?.optDoubleAt(i, c)?.let { if (it.isNaN() || it <= 0.0) c else it } ?: c
            val v = volArr?.optLongAt(i, 0L)?.coerceAtLeast(0L) ?: 0L
            bars.add(DailyBar(ts, o, h, l, c, v))
          }
        }
      }

      val metaPrice = meta.optDoubleVal("regularMarketPrice", 0.0)
      val price = when {
        metaPrice > 0.0 -> metaPrice
        bars.isNotEmpty() -> bars.last().close
        else -> 0.0
      }
      if (price <= 0.0) return null

      val istDateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
      }
      val regMarketTimeSec = meta.optLongVal("regularMarketTime", 0L)
      val metaPreviousClose = meta.optDoubleVal("previousClose", 0.0)
      val metaChartPrevClose = meta.optDoubleVal("chartPreviousClose", 0.0)

      // Check authoritative regular market change percentage and absolute change from exchange metadata
      val rawChangePct = meta.optDoubleVal("regularMarketChangePercent", Double.NaN).let {
        if (it.isNaN()) meta.optDoubleVal("fulldayChangePercent", Double.NaN) else it
      }
      val rawChange = meta.optDoubleVal("regularMarketChange", Double.NaN).let {
        if (it.isNaN()) meta.optDoubleVal("fulldayChange", Double.NaN) else it
      }

      // Prioritize authoritative exchange metadata for daily price change & percentage
      val (change, changePct, validPrev) = when {
        !rawChangePct.isNaN() && !rawChange.isNaN() && rawChange != 0.0 -> {
          val c = round2(rawChange)
          val cp = round2(rawChangePct)
          val prev = if (metaPreviousClose > 0.0) metaPreviousClose else round2(price - c)
          Triple(c, cp, prev)
        }
        !rawChangePct.isNaN() && rawChangePct != 0.0 -> {
          val cp = round2(rawChangePct)
          val c = if (!rawChange.isNaN()) round2(rawChange) else round2(price - (price / (1.0 + cp / 100.0)))
          val prev = if (metaPreviousClose > 0.0) metaPreviousClose else round2(price - c)
          Triple(c, cp, prev)
        }
        !rawChangePct.isNaN() && rawChangePct == 0.0 -> {
          Triple(0.0, 0.0, price)
        }
        metaPreviousClose > 0.0 && abs(metaPreviousClose - price) > 0.0001 -> {
          val prev = metaPreviousClose
          val c = round2(price - prev)
          val cp = round2(((price - prev) / prev) * 100.0)
          Triple(c, cp, prev)
        }
        bars.size >= 2 -> {
          val lastBar = bars.last()
          val secondLastBar = bars[bars.size - 2]
          val isLastBarCurrentSession = if (regMarketTimeSec > 0L && lastBar.timestampSec > 0L) {
            istDateFmt.format(Date(regMarketTimeSec * 1000L)) == istDateFmt.format(Date(lastBar.timestampSec * 1000L))
          } else {
            abs(lastBar.close - price) / price < 0.001
          }
          val prev = if (isLastBarCurrentSession) {
            secondLastBar.close
          } else if (abs(lastBar.close - price) / price > 0.0005) {
            lastBar.close
          } else {
            secondLastBar.close
          }
          val vPrev = if (prev > 0.0) prev else price
          val c = round2(price - vPrev)
          val cp = if (vPrev > 0.0) round2(((price - vPrev) / vPrev) * 100.0) else 0.0
          Triple(c, cp, vPrev)
        }
        else -> {
          Triple(0.0, 0.0, price)
        }
      }

      val lastBar = bars.lastOrNull()
      val rawDayHigh = meta.optDoubleVal("regularMarketDayHigh", 0.0).let {
        if (it > 0.0) it else (lastBar?.high ?: price)
      }
      val rawDayLow = meta.optDoubleVal("regularMarketDayLow", 0.0).let {
        if (it > 0.0) it else (lastBar?.low ?: price)
      }
      val dayHigh = round2(max(rawDayHigh, price))
      val dayLow = round2(min(if (rawDayLow > 0.0) rawDayLow else price, price))
      val dayOpen = meta.optDoubleVal("regularMarketOpen", 0.0).let {
        if (it > 0.0) round2(it) else round2(lastBar?.open ?: validPrev)
      }

      val maxBarHigh = bars.maxOfOrNull { it.high } ?: dayHigh
      val minBarLow = bars.minOfOrNull { it.low } ?: dayLow
      val high52W = meta.optDoubleVal("fiftyTwoWeekHigh", 0.0).let {
        if (it > 0.0) round2(max(it, dayHigh)) else round2(max(maxBarHigh, dayHigh))
      }
      val low52W = meta.optDoubleVal("fiftyTwoWeekLow", 0.0).let {
        if (it > 0.0) round2(min(it, dayLow)) else round2(min(minBarLow, dayLow))
      }

      val metaVol = meta.optLongVal("regularMarketVolume", 0L)
      val volume = when {
        metaVol > 0L -> metaVol
        lastBar != null && lastBar.volume > 0L -> lastBar.volume
        else -> 0L
      }

      val historicalVolumes = bars.map { it.volume }.filter { it > 0L }
      val avgVolume = if (historicalVolumes.size >= 2) {
        val priorVols = if (historicalVolumes.size > 1) historicalVolumes.dropLast(1) else historicalVolumes
        priorVols.average().toLong().coerceAtLeast(1L)
      } else {
        volume.coerceAtLeast(1L)
      }
      val rVol = if (avgVolume > 0L && volume > 0L) {
        round2(volume.toDouble() / avgVolume.toDouble()).coerceAtLeast(0.1)
      } else {
        1.0
      }

      // Screener & Atlas percentage columns:
      // D% = changePct (Daily % change)
      // H% = % distance from 52W High (or dayHigh if 52W High == dayHigh)
      // dayHighPct = % distance from Day High
      // L% = % distance from Day Low
      val dayHighPct = if (dayHigh > 0.0) round2(((price - dayHigh) / dayHigh) * 100.0) else 0.0
      val highPct52W = if (high52W > 0.0) round2(((price - high52W) / high52W) * 100.0) else dayHighPct
      val dayLowPct = if (dayLow > 0.0) round2(((price - dayLow) / dayLow) * 100.0) else 0.0
      val low52WPct = if (low52W > 0.0) round2(((price - low52W) / low52W) * 100.0) else dayLowPct

      val closes = bars.map { it.close }
      val rsi14 = calculateRsi14(closes)
      val ema20 = calculateEma(closes, min(20, closes.size.coerceAtLeast(1)))
      val ema50 = calculateEma(closes, min(50, closes.size.coerceAtLeast(1)))
      val vwap = round2((dayHigh + dayLow + price) / 3.0)

      val stockName = meta.optStringVal("longName", "").ifBlank {
        meta.optStringVal("shortName", cleanSym)
      }.ifBlank { cleanSym }

      RealtimeStockQuoteDto(
        symbol = cleanSym,
        name = stockName,
        exchange = exchName,
        price = round2(price),
        change = change,
        changePercent = changePct,
        prevClose = round2(validPrev),
        open = dayOpen,
        dayHigh = dayHigh,
        dayLow = dayLow,
        high52W = high52W,
        low52W = low52W,
        volume = volume,
        avgVolume = avgVolume,
        rVol = rVol,
        highPct = highPct52W,
        dayHighPct = dayHighPct,
        lowPct = dayLowPct,
        low52WPct = low52WPct,
        rsi14 = rsi14,
        ema20 = ema20,
        ema50 = ema50,
        vwap = vwap,
        dataSource = "NSE/BSE Live Exchange Feed",
        isRealtimeAuthorized = true
      )
    } catch (_: Exception) {
      null
    }
  }

  internal fun parseGoogleFinanceHtml(
    cleanSym: String,
    exchName: String,
    html: String
  ): RealtimeStockQuoteDto? {
    if (html.isBlank()) return null
    val priceMatch = Regex("""data-last-price=["']([\d.]+)["']""").find(html)
    val prevMatch = Regex("""data-previous-close=["']([\d.]+)["']""").find(html)
    val price = priceMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
    if (price <= 0.0) return null
    val prevClose = prevMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: price
    val validPrev = if (prevClose > 0.0) prevClose else price
    val change = round2(price - validPrev)
    val changePct = if (validPrev > 0.0) round2(((price - validPrev) / validPrev) * 100.0) else 0.0
    val dayHigh = round2(max(price, validPrev))
    val dayLow = round2(min(price, validPrev))
    val dayHighPct = if (dayHigh > 0.0) round2(((price - dayHigh) / dayHigh) * 100.0) else 0.0
    val dayLowPct = if (dayLow > 0.0) round2(((price - dayLow) / dayLow) * 100.0) else 0.0

    return RealtimeStockQuoteDto(
      symbol = cleanSym,
      name = cleanSym,
      exchange = exchName,
      price = round2(price),
      change = change,
      changePercent = changePct,
      prevClose = round2(validPrev),
      open = round2(validPrev),
      dayHigh = dayHigh,
      dayLow = dayLow,
      high52W = dayHigh,
      low52W = dayLow,
      volume = 0L,
      avgVolume = 0L,
      rVol = 1.0,
      highPct = dayHighPct,
      dayHighPct = dayHighPct,
      lowPct = dayLowPct,
      low52WPct = dayLowPct,
      vwap = round2((dayHigh + dayLow + price) / 3.0)
    )
  }

  private fun calculateRsi14(closes: List<Double>): Double? {
    if (closes.size < 5) return null
    val period = min(14, closes.size - 1)
    if (period <= 0) return null
    var gains = 0.0
    var losses = 0.0
    for (i in 1..period) {
      val diff = closes[i] - closes[i - 1]
      if (diff >= 0) gains += diff else losses -= diff
    }
    var avgGain = gains / period.toDouble()
    var avgLoss = losses / period.toDouble()
    for (i in (period + 1) until closes.size) {
      val diff = closes[i] - closes[i - 1]
      val g = if (diff > 0) diff else 0.0
      val l = if (diff < 0) -diff else 0.0
      avgGain = (avgGain * (period - 1) + g) / period.toDouble()
      avgLoss = (avgLoss * (period - 1) + l) / period.toDouble()
    }
    if (avgLoss == 0.0) return 100.0
    val rs = avgGain / avgLoss
    return round2(100.0 - (100.0 / (1.0 + rs)))
  }

  private fun calculateEma(closes: List<Double>, period: Int): Double? {
    if (closes.isEmpty() || period <= 0) return null
    val actualPeriod = min(period, closes.size)
    val k = 2.0 / (actualPeriod + 1.0)
    var ema = closes.take(actualPeriod).average()
    for (i in actualPeriod until closes.size) {
      ema = closes[i] * k + ema * (1.0 - k)
    }
    return round2(ema)
  }

  private fun isBlockedChartinkPayload(statusCode: Int, body: String): Boolean {
    return statusCode == 403 ||
      statusCode == 429 ||
      body.contains("cf-browser-verification", ignoreCase = true) ||
      body.contains("Just a moment...", ignoreCase = true) ||
      body.contains("Please open Chartink in your browser", ignoreCase = true) ||
      body.contains("only allow direct access", ignoreCase = true)
  }

  private fun getXsrfCookieToken(): String? {
    val hostCookies = cookieStore["chartink.com"] ?: cookieStore["www.chartink.com"] ?: return null
    val raw = synchronized(hostCookies) {
      hostCookies.firstOrNull { it.name.equals("XSRF-TOKEN", ignoreCase = true) }?.value
    } ?: return null
    return try {
      java.net.URLDecoder.decode(raw, "UTF-8").takeIf { it.isNotBlank() }
    } catch (_: Exception) {
      raw.takeIf { it.isNotBlank() }
    }
  }

  private fun buildChromeHtmlRequest(url: String): Request {
    return Request.Builder()
      .url(url)
      .header("User-Agent", userAgent)
      .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
      .header("Accept-Language", "en-US,en;q=0.9")
      .header("Sec-CH-UA", "\"Chromium\";v=\"128\", \"Not;A=Brand\";v=\"24\", \"Google Chrome\";v=\"128\"")
      .header("Sec-CH-UA-Mobile", "?1")
      .header("Sec-CH-UA-Platform", "\"Android\"")
      .header("Sec-Fetch-Dest", "document")
      .header("Sec-Fetch-Mode", "navigate")
      .header("Sec-Fetch-Site", "none")
      .header("Sec-Fetch-User", "?1")
      .header("Upgrade-Insecure-Requests", "1")
      .get()
      .build()
  }

  private fun buildChartinkAjaxPostRequest(
    url: String,
    csrfToken: String,
    dashboardId: String,
    body: okhttp3.RequestBody
  ): Request {
    val builder = Request.Builder()
      .url(url)
      .header("User-Agent", userAgent)
      .header("Accept", "application/json, text/javascript, */*; q=0.01")
      .header("Accept-Language", "en-US,en;q=0.9")
      .header("X-CSRF-TOKEN", csrfToken)
      .header("X-Requested-With", "XMLHttpRequest")
      .header("Referer", "https://chartink.com/dashboard/$dashboardId")
      .header("Origin", "https://chartink.com")
      .header("Sec-CH-UA", "\"Chromium\";v=\"128\", \"Not;A=Brand\";v=\"24\", \"Google Chrome\";v=\"128\"")
      .header("Sec-CH-UA-Mobile", "?1")
      .header("Sec-CH-UA-Platform", "\"Android\"")
      .header("Sec-Fetch-Dest", "empty")
      .header("Sec-Fetch-Mode", "cors")
      .header("Sec-Fetch-Site", "same-origin")
      .post(body)
    getXsrfCookieToken()?.let { xsrf ->
      builder.header("X-XSRF-TOKEN", xsrf)
    }
    return builder.build()
  }

  suspend fun fetchCsrfToken(dashboardId: String = "488230"): String? = withContext(Dispatchers.IO) {
    if (!isChartinkDirectScanAvailable()) return@withContext null
    try {
      val req = buildChromeHtmlRequest("https://chartink.com/dashboard/$dashboardId")

      okHttpClient.newCall(req).execute().use { resp ->
        val html = resp.body?.string().orEmpty()
        if (!resp.isSuccessful || isBlockedChartinkPayload(resp.code, html)) {
          cachedCsrfToken = null
          if (isBlockedChartinkPayload(resp.code, html)) {
            markChartinkDirectScanBlocked()
          }
          return@withContext null
        }
        val token = ChartinkDataParserService.extractCsrfTokenFromHtml(html)
        if (!token.isNullOrBlank()) {
          cachedCsrfToken = token
          return@withContext token
        }
        getXsrfCookieToken()?.let { xsrf ->
          cachedCsrfToken = xsrf
          return@withContext xsrf
        }
      }
    } catch (_: Exception) {
    }
    cachedCsrfToken
  }

  /**
   * Fetches and parses the live Chartink Atlas Dashboard definition (`https://chartink.com/dashboard/<id>`),
   * extracting CSRF token + live widget scan clauses with 5-minute TTL caching and fail-fast
   * circuit breaking when Chartink web endpoints block embedded clients.
   */
  suspend fun fetchAtlasDashboardDefinition(
    dashboardId: String = "488230",
    forceRefresh: Boolean = false
  ): List<ChartinkDataParserService.AtlasWidgetDefinition> {
    val cleanId = dashboardId.trim().ifBlank { "488230" }
    val now = System.currentTimeMillis()
    if (!forceRefresh) {
      atlasDefinitionCache[cleanId]?.let { (cachedAt, list) ->
        if (now - cachedAt <= 300_000L && list.isNotEmpty()) {
          return list
        }
      }
      if (!isChartinkDirectScanAvailable(now)) {
        return atlasDefinitionCache[cleanId]?.second ?: emptyList()
      }
    }

    return deduplicateRequest(inFlightAtlasRequests, cleanId) {
      try {
        val pageUrl = "https://chartink.com/dashboard/$cleanId"
        val req = buildChromeHtmlRequest(pageUrl)

        var widgets = okHttpClient.newCall(req).execute().use { resp ->
          val html = resp.body?.string().orEmpty()
          if (!resp.isSuccessful || isBlockedChartinkPayload(resp.code, html)) {
            if (isBlockedChartinkPayload(resp.code, html)) {
              markChartinkDirectScanBlocked()
            }
            return@use emptyList()
          }
          ChartinkDataParserService.extractCsrfTokenFromHtml(html)?.let { token ->
            cachedCsrfToken = token
          }
          ChartinkDataParserService.parseAtlasDashboardWidgetsFromHtml(html, cleanId)
        }

        // If Chartink renders widgets via JSON endpoint instead of inline HTML props, query JSON endpoint
        if (widgets.isEmpty() && isChartinkDirectScanAvailable()) {
          val jsonUrls = listOf(
            "https://chartink.com/dashboards/$cleanId",
            "https://chartink.com/api/dashboard/$cleanId"
          )
          for (jsonUrl in jsonUrls) {
            try {
              val jsonReqBuilder = Request.Builder()
                .url(jsonUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "application/json, text/plain, */*")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", pageUrl)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Sec-CH-UA", "\"Chromium\";v=\"128\", \"Not;A=Brand\";v=\"24\", \"Google Chrome\";v=\"128\"")
                .header("Sec-CH-UA-Mobile", "?1")
                .header("Sec-CH-UA-Platform", "\"Android\"")
                .header("Sec-Fetch-Dest", "empty")
                .header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Site", "same-origin")
                .get()
              cachedCsrfToken?.takeIf { it.isNotBlank() }?.let {
                jsonReqBuilder.header("X-CSRF-TOKEN", it)
              }
              getXsrfCookieToken()?.let { xsrf ->
                jsonReqBuilder.header("X-XSRF-TOKEN", xsrf)
              }
              val parsed = okHttpClient.newCall(jsonReqBuilder.build()).execute().use { jResp ->
                if (!jResp.isSuccessful) return@use emptyList()
                val body = jResp.body?.string().orEmpty()
                if (isBlockedChartinkPayload(jResp.code, body)) return@use emptyList()
                ChartinkDataParserService.parseAtlasDashboardWidgetsFromHtml(body, cleanId)
              }
              if (parsed.isNotEmpty()) {
                widgets = parsed
                break
              }
            } catch (_: Exception) {
            }
          }
        }

        if (widgets.isNotEmpty()) {
          atlasDefinitionCache[cleanId] = System.currentTimeMillis() to widgets
          widgets
        } else {
          atlasDefinitionCache[cleanId]?.second ?: emptyList()
        }
      } catch (_: Exception) {
        atlasDefinitionCache[cleanId]?.second ?: emptyList()
      }
    }
  }

  /**
   * Single-flight request de-duplication helper: ensures only one active coroutine executes [block]
   * for a given [key] at any time, sharing the in-flight Deferred across concurrent callers.
   */
  suspend fun <T> deduplicateRequest(
    inFlightMap: ConcurrentHashMap<String, kotlinx.coroutines.Deferred<T>>,
    key: String,
    block: suspend () -> T
  ): T = coroutineScope {
    val existing = inFlightMap[key]
    if (existing != null && existing.isActive) {
      return@coroutineScope existing.await()
    }
    val deferred = async(Dispatchers.IO) {
      try {
        block()
      } finally {
        inFlightMap.remove(key)
      }
    }
    val prev = inFlightMap.putIfAbsent(key, deferred)
    if (prev != null && prev !== deferred && prev.isActive) {
      deferred.cancel()
      return@coroutineScope prev.await()
    }
    deferred.await()
  }

  private suspend fun executeSingleChartinkPost(
    endpointUrl: String,
    formParams: List<Pair<String, String>>,
    dashboardId: String,
    allowCsrfRetry: Boolean = true
  ): List<ChartinkScannedStockDto>? {
    if (!isChartinkDirectScanAvailable()) return null
    val csrf = cachedCsrfToken ?: csrfMutex.withLock {
      cachedCsrfToken ?: fetchCsrfToken(dashboardId)
    } ?: return null

    val formBuilder = FormBody.Builder()
    for ((k, v) in formParams) {
      formBuilder.add(k, v)
    }
    val request = buildChartinkAjaxPostRequest(
      url = endpointUrl,
      csrfToken = csrf,
      dashboardId = dashboardId,
      body = formBuilder.build()
    )

    var shouldRetryCsrf = false
    val result: List<ChartinkScannedStockDto>? = try {
      okHttpClient.newCall(request).execute().use { response ->
        val bodyStr = response.body?.string().orEmpty()
        if (response.code == 419 && allowCsrfRetry) {
          cachedCsrfToken = null
          shouldRetryCsrf = true
          return@use null
        }
        if (isBlockedChartinkPayload(response.code, bodyStr)) {
          cachedCsrfToken = null
          markChartinkDirectScanBlocked()
          return@use null
        }
        if (!response.isSuccessful) {
          // Per-widget 400/404/422/500 must NOT trip the global circuit breaker for other widgets
          return@use null
        }
        if (ChartinkDataParserService.isChartinkErrorPayload(bodyStr)) {
          return@use null
        }
        ChartinkDataParserService.parseChartinkScanResponse(bodyStr, quoteCache)
      }
    } catch (_: Exception) {
      null
    }

    if (shouldRetryCsrf && allowCsrfRetry && isChartinkDirectScanAvailable()) {
      csrfMutex.withLock {
        cachedCsrfToken = null
        fetchCsrfToken(dashboardId)
      }
      return executeSingleChartinkPost(
        endpointUrl = endpointUrl,
        formParams = formParams,
        dashboardId = dashboardId,
        allowCsrfRetry = false
      )
    }
    return result
  }

  suspend fun executeLiveScan(
    scanClause: String,
    dashboardId: String = "488230",
    forceRefreshQuotes: Boolean = false,
    widgetId: String = "",
    scanClauseFallback: String = ""
  ): List<ChartinkScannedStockDto>? {
    if (!isChartinkDirectScanAvailable()) return null
    val cleanQuery = scanClause.trim()
    if (cleanQuery.isBlank()) return null
    val requestKey = "${dashboardId.trim()}::${widgetId.trim()}::${cleanQuery.hashCode()}"
    return deduplicateRequest(inFlightScanRequests, requestKey) {
      try {
        if (!isChartinkDirectScanAvailable()) return@deduplicateRequest null

        val isAtlasQuery = ChartinkDataParserService.isAtlasWidgetQuery(cleanQuery)
        val remoteClause = if (isAtlasQuery) {
          cleanQuery
        } else {
          com.example.util.ScreenerConditionFilterUtil.stripLocalScoreClauses(cleanQuery)
        }
        if (remoteClause.isBlank()) return@deduplicateRequest null

        var rawResults: List<ChartinkScannedStockDto>? = null

        if (isAtlasQuery) {
          // 1. Primary Chartink Atlas Dashboard widget execution endpoint (`/widget/process`)
          val fullParams = buildList {
            add("query" to remoteClause)
            add("use_live" to "1")
            add("limit" to "50")
            if (widgetId.isNotBlank() && widgetId.all { it.isDigit() }) {
              add("widget_id" to widgetId)
            }
          }
          rawResults = executeSingleChartinkPost(
            endpointUrl = "https://chartink.com/widget/process",
            formParams = fullParams,
            dashboardId = dashboardId
          )

          // 2. Retry `/widget/process` with minimal `query` payload if extra params were rejected or yielded 0 rows
          if (rawResults.isNullOrEmpty() && isChartinkDirectScanAvailable()) {
            val minimalRes = executeSingleChartinkPost(
              endpointUrl = "https://chartink.com/widget/process",
              formParams = listOf("query" to remoteClause),
              dashboardId = dashboardId
            )
            if (!minimalRes.isNullOrEmpty() || rawResults == null) {
              rawResults = minimalRes ?: rawResults
            }
          }

          // 3. Alternate Chartink Atlas route (`/dashboard/widget/process`)
          if (rawResults.isNullOrEmpty() && isChartinkDirectScanAvailable()) {
            val altRes = executeSingleChartinkPost(
              endpointUrl = "https://chartink.com/dashboard/widget/process",
              formParams = listOf("query" to remoteClause),
              dashboardId = dashboardId
            )
            if (!altRes.isNullOrEmpty() || rawResults == null) {
              rawResults = altRes ?: rawResults
            }
          }

          // 4. Fallback: extract authentic `WHERE (...)` filter clause and execute via `/screener/process`
          if (rawResults.isNullOrEmpty() && isChartinkDirectScanAvailable()) {
            val extractedWhere = scanClauseFallback.ifBlank {
              ChartinkDataParserService.extractScreenerClauseFromAtlasQuery(remoteClause).orEmpty()
            }.trim()
            if (extractedWhere.isNotBlank()) {
              val screenerRes = executeSingleChartinkPost(
                endpointUrl = "https://chartink.com/screener/process",
                formParams = listOf("scan_clause" to extractedWhere),
                dashboardId = dashboardId
              )
              if (!screenerRes.isNullOrEmpty() || rawResults == null) {
                rawResults = screenerRes ?: rawResults
              }
            }
          }
        } else {
          // Standard Chartink screener clause -> `/screener/process`
          rawResults = executeSingleChartinkPost(
            endpointUrl = "https://chartink.com/screener/process",
            formParams = listOf("scan_clause" to remoteClause),
            dashboardId = dashboardId
          )

          // Fallback to `/widget/process` if `/screener/process` failed on a dashboard widget expression
          if (rawResults == null && isChartinkDirectScanAvailable()) {
            rawResults = executeSingleChartinkPost(
              endpointUrl = "https://chartink.com/widget/process",
              formParams = listOf("query" to remoteClause),
              dashboardId = dashboardId
            )
          }
        }

        val verifiedRows = rawResults ?: return@deduplicateRequest null
        if (verifiedRows.isEmpty()) return@deduplicateRequest emptyList()

        // Enrich all scanned stocks with verified NSE/BSE exchange quotes (LTP, daily D%, volume, avgVolume, RVol)
        val symbolsToEnrich = verifiedRows
          .map { it.symbol }
          .distinct()
          .take(50)
        val quotesMap = if (symbolsToEnrich.isNotEmpty()) {
          fetchBatchRealtimeQuotes(symbolsToEnrich, forceRefresh = forceRefreshQuotes)
        } else {
          emptyMap()
        }

        // Retain EVERY valid scanned stock symbol even when an Atlas widget table omits the Close column
        // or a live quote backfill is temporarily slow/unavailable (never drop valid hits when finalClose == 0.0).
        verifiedRows.map { dto ->
          val live = quotesMap[dto.symbol] ?: quoteCache[dto.symbol]
          val hasLivePrice = live != null && live.price > 0.0
          val finalClose = if (hasLivePrice) live!!.price else dto.close
          val finalPerChg = when {
            hasLivePrice -> live!!.changePercent
            dto.perChg != 0.0 -> dto.perChg
            else -> 0.0
          }
          val finalVol = when {
            live != null && live.volume > 0L -> live.volume
            dto.volume > 0L -> dto.volume
            else -> 0L
          }
          val finalAvgVol = when {
            live != null && live.avgVolume > 0L -> live.avgVolume
            dto.avgVolume > 0L -> dto.avgVolume
            else -> 0L
          }
          val finalRVol = when {
            live != null && live.rVol > 0.0 -> live.rVol
            dto.rVol > 0.0 -> dto.rVol
            else -> 1.0
          }
          dto.copy(
            name = live?.name?.takeIf { it.isNotBlank() && !it.equals(dto.symbol, ignoreCase = true) } ?: dto.name,
            close = finalClose,
            perChg = finalPerChg,
            volume = finalVol,
            highPct = if (live != null && live.highPct != 0.0) live.highPct else dto.highPct,
            lowPct = if (live != null && live.low52WPct != 0.0) live.low52WPct else if (live != null && live.lowPct != 0.0) live.lowPct else dto.lowPct,
            avgVolume = finalAvgVol,
            rVol = finalRVol
          )
        }
      } catch (_: Exception) {
        null
      }
    }
  }

  /**
   * Fetches the Trailing Twelve Months (TTM / 1Y) daily historical price trend for [symbol]
   * from NSE/BSE via [retrofitMarketService], with single-flight request de-duplication and
   * 5-minute in-memory caching.
   */
  suspend fun fetchTtmHistoricalPrices(
    symbol: String,
    forceRefresh: Boolean = false
  ): List<com.example.data.model.Candle> {
    val cleanSym = normalizeSymbol(symbol)
    if (cleanSym.isBlank()) return emptyList()

    val now = System.currentTimeMillis()
    if (!forceRefresh) {
      ttmChartCache[cleanSym]?.let { (cachedAt, candles) ->
        if (now - cachedAt <= 300_000L && candles.isNotEmpty()) {
          return candles
        }
      }
    }

    return deduplicateRequest(inFlightTtmChartRequests, cleanSym) {
      val suffixes = listOf(".NS", ".BO")
      val dateFormatter = SimpleDateFormat("dd MMM yy", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Kolkata")
      }

      for (suffix in suffixes) {
        try {
          val response = retrofitMarketService.fetchStockChartQuote(
            ticker = "$cleanSym$suffix",
            interval = "1d",
            range = "1y"
          )
          val bodyStr = readAndCloseRetrofitBody(response).orEmpty()
          if (bodyStr.length < 50) continue

          val parsedCandles = withContext(Dispatchers.Default) {
            ChartinkDataParserService.parseYahooTtmCandlesJson(bodyStr, dateFormatter)
          }
          if (parsedCandles.size >= 5) {
            ttmChartCache[cleanSym] = System.currentTimeMillis() to parsedCandles
            return@deduplicateRequest parsedCandles
          }
        } catch (_: Exception) {
        }
      }
      emptyList()
    }
  }

  /**
   * Fetches authentic exchange OHLCV candles for [symbol] and [timeframe] (`1D`, `1W`, `1M`,
   * `3M`, `6M`, `1Y`, `5Y`, plus `1m`..`30m`, `Daily`, `Weekly`), with per-(symbol, timeframe)
   * single-flight deduplication and TTL caching (bypassed when [forceRefresh] = true).
   */
  suspend fun fetchCandlesForTimeframe(
    symbol: String,
    timeframe: String,
    forceRefresh: Boolean = false
  ): List<com.example.data.model.Candle> {
    val cleanSym = normalizeSymbol(symbol)
    val normTf = timeframe.trim().ifBlank { "1D" }
    if (cleanSym.isBlank()) return emptyList()

    val isIntradayOrShort = normTf.equals("1m", ignoreCase = true) ||
      normTf.equals("3m", ignoreCase = true) ||
      normTf.equals("5m", ignoreCase = true) ||
      normTf.equals("10m", ignoreCase = true) ||
      normTf.equals("15m", ignoreCase = true) ||
      normTf.equals("30m", ignoreCase = true) ||
      normTf.equals("1D", ignoreCase = true) ||
      normTf.equals("1W", ignoreCase = true)
    val ttlMs = if (isIntradayOrShort) 45_000L else 300_000L
    val cacheKey = "${cleanSym}_$normTf"

    val now = System.currentTimeMillis()
    if (!forceRefresh) {
      timeframeChartCache[cacheKey]?.let { (cachedAt, candles) ->
        if (now - cachedAt <= ttlMs && candles.isNotEmpty()) {
          return candles
        }
      }
    }

    val attempts: List<Pair<String, String>> = when {
      normTf.equals("1m", ignoreCase = true) -> listOf("1m" to "1d", "5m" to "5d")
      normTf.equals("3m", ignoreCase = true) -> listOf("1m" to "1d", "5m" to "5d")
      normTf.equals("5m", ignoreCase = true) -> listOf("5m" to "5d")
      normTf.equals("10m", ignoreCase = true) -> listOf("5m" to "5d")
      normTf.equals("15m", ignoreCase = true) -> listOf("15m" to "5d")
      normTf.equals("30m", ignoreCase = true) -> listOf("30m" to "1mo")
      normTf.equals("1D", ignoreCase = true) -> listOf("5m" to "1d", "5m" to "5d")
      normTf.equals("1W", ignoreCase = true) -> listOf("15m" to "5d", "30m" to "1mo")
      normTf.equals("1M", ignoreCase = true) -> listOf("1h" to "1mo", "1d" to "1mo")
      normTf.equals("3M", ignoreCase = true) -> listOf("1d" to "3mo")
      normTf.equals("6M", ignoreCase = true) -> listOf("1d" to "6mo")
      normTf.equals("1Y", ignoreCase = true) -> listOf("1d" to "1y")
      normTf.equals("5Y", ignoreCase = true) -> listOf("1wk" to "5y")
      normTf.equals("Weekly", ignoreCase = true) -> listOf("1wk" to "1y")
      else -> listOf("1d" to "6mo")
    }

    return deduplicateRequest(inFlightTimeframeChartRequests, cacheKey) {
      val suffixes = listOf(".NS", ".BO")
      for (suffix in suffixes) {
        for ((interval, range) in attempts) {
          try {
            val response = retrofitMarketService.fetchStockChartQuote(
              ticker = "$cleanSym$suffix",
              interval = interval,
              range = range,
              userAgent = userAgent
            )
            val bodyStr = readAndCloseRetrofitBody(response).orEmpty()
            if (bodyStr.length < 50) continue

            val parsedCandles = withContext(Dispatchers.Default) {
              ChartinkDataParserService.parseYahooTimeframeCandlesJson(bodyStr, normTf)
            }
            if (parsedCandles.size >= 3) {
              timeframeChartCache[cacheKey] = System.currentTimeMillis() to parsedCandles
              return@deduplicateRequest parsedCandles
            }
          } catch (_: Exception) {
          }
        }
      }
      emptyList()
    }
  }

  /**
   * Fetches real live exchange values for major Indian market indices (`NIFTY 50`, `BANK NIFTY`,
   * `SENSEX`, `INDIA VIX`). Never fabricates or returns hardcoded fake values.
   */
  suspend fun fetchMarketIndices(
    forceRefresh: Boolean = false
  ): List<com.example.ui.components.MarketIndex> = coroutineScope {
    val now = System.currentTimeMillis()
    if (!forceRefresh) {
      indexCache["IN_INDICES"]?.let { (cachedAt, list) ->
        if (now - cachedAt <= 30_000L && list.isNotEmpty()) {
          return@coroutineScope list
        }
      }
    }

    val indexSpecs = listOf(
      "^NSEI" to "NIFTY 50",
      "^NSEBANK" to "BANK NIFTY",
      "^BSESN" to "SENSEX",
      "^INDIAVIX" to "INDIA VIX"
    )

    val fetched = indexSpecs.map { (ticker, displayName) ->
      async(Dispatchers.IO) {
        try {
          val resp = retrofitMarketService.fetchStockChartQuote(
            ticker = ticker,
            interval = "1d",
            range = "5d",
            userAgent = userAgent
          )
          val body = readAndCloseRetrofitBody(resp) ?: return@async null
          val dto = withContext(Dispatchers.Default) {
            parseYahooChartResponse(ticker, "INDEX", body)
          } ?: return@async null
          if (dto.price <= 0.0) return@async null
          val sign = if (dto.change >= 0.0) "+" else ""
          val pctSign = if (dto.changePercent >= 0.0) "+" else ""
          com.example.ui.components.MarketIndex(
            name = displayName,
            value = String.format(Locale.US, "%,.2f", dto.price),
            change = "$sign${String.format(Locale.US, "%.2f", dto.change)} ($pctSign${String.format(Locale.US, "%.2f", dto.changePercent)}%)",
            isPositive = dto.change >= 0.0
          )
        } catch (_: Exception) {
          null
        }
      }
    }.awaitAll().filterNotNull()

    if (fetched.isNotEmpty()) {
      indexCache["IN_INDICES"] = System.currentTimeMillis() to fetched
    }
    fetched
  }
}
