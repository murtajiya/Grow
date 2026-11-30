package com.example.data.network

import com.squareup.moshi.Moshi
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

/**
 * Dedicated Kotlin-based data parsing service for Chartink API responses (`/screener/process`,
 * Inertia widget JSON payloads, and scraped screener/Atlas table cells).
 *
 * Responsibilities:
 * - Accurately identifies and extracts numerical values (`close`/`price`/`ltp`, `per_chg`/`D%`,
 *   `H%`, `L%`, `volume`, `rVol`) from Chartink API responses to resolve the `0.0%` display issue.
 * - Deterministically backfills missing or `0.0%` daily change when `close` and `prevClose`/`open`
 *   or live quote metrics are available.
 * - Robustly formats percentages (`+` sign for positive, configurable decimal places), volumes
 *   (`Cr`, `L`, `K`), and price metrics (`₹` with Indian/standard grouping) while preserving
 *   UI color coding (`#10B981` green for positive, `#EF4444` red for negative).
 */
object ChartinkDataParserService {

  const val POSITIVE_HEX = "#10B981"
  const val NEGATIVE_HEX = "#EF4444"
  const val NEUTRAL_HEX = "#94A3B8"

  const val POSITIVE_COLOR_INT: Long = 0xFF10B981
  const val NEGATIVE_COLOR_INT: Long = 0xFFEF4444
  const val NEUTRAL_COLOR_INT: Long = 0xFF94A3B8

  private val moshi: Moshi by lazy { Moshi.Builder().build() }
  private val mapAdapter by lazy { moshi.adapter(Map::class.java) }
  private val listAdapter by lazy { moshi.adapter(List::class.java) }

  private val numericRegex = Regex("[-+]?[0-9]*\\.?[0-9]+")
  private val htmlTagRegex = Regex("<[^>]*>")
  private val stockHrefRegex = Regex("/stocks(?:-new)?/([A-Za-z0-9_&-]+)(?:\\.html)?", RegexOption.IGNORE_CASE)

  data class ParsedScreenerRow(
    val sr: Int = 1,
    val symbol: String,
    val name: String,
    val bseCode: String = "",
    val closePrice: Double,
    val perChg: Double,
    val highPct: Double,
    val lowPct: Double,
    val volume: Long,
    val rVol: Double,
    val avgVolume: Long = 0L,
    val extraIndicators: Map<String, String> = emptyMap()
  ) {
    fun toScannedStockDto(): ChartinkScannedStockDto {
      return ChartinkScannedStockDto(
        sr = sr,
        symbol = symbol,
        name = name,
        bseCode = bseCode,
        close = closePrice,
        perChg = perChg,
        volume = volume,
        highPct = highPct,
        lowPct = lowPct,
        avgVolume = avgVolume,
        rVol = rVol
      )
    }
  }

  /**
   * Parses a Chartink `/screener/process` or dashboard widget JSON payload into a list of
   * [ChartinkScannedStockDto] items, resolving `0.0%` change values whenever `prev_close`, `open`,
   * or alternate percentage keys (`D%`, `per_change`, `change_pct`) are present.
   */
  fun parseChartinkScanResponse(
    jsonPayload: String,
    fallbackQuotes: Map<String, RealtimeStockQuoteDto> = emptyMap()
  ): List<ChartinkScannedStockDto> {
    return parseDetailedScreenerRows(jsonPayload, fallbackQuotes).map { it.toScannedStockDto() }
  }

  /**
   * Parses a Yahoo Finance `/v8/finance/chart/{ticker}?interval=1d&range=1y` JSON payload into
   * a chronological list of daily [com.example.data.model.Candle] items for the TTM performance graph.
   */
  fun parseYahooTtmCandlesJson(
    jsonPayload: String,
    dateFormatter: java.text.SimpleDateFormat
  ): List<com.example.data.model.Candle> {
    val trimmed = jsonPayload.trim()
    if (!trimmed.startsWith("{")) return emptyList()
    return try {
      val root = mapAdapter.fromJson(trimmed) ?: return emptyList()
      val chartMap = root["chart"] as? Map<*, *> ?: return emptyList()
      val results = chartMap["result"] as? List<*> ?: return emptyList()
      val firstResult = results.firstOrNull() as? Map<*, *> ?: return emptyList()
      val timestamps = firstResult["timestamp"] as? List<*> ?: return emptyList()
      val indicators = firstResult["indicators"] as? Map<*, *> ?: return emptyList()
      val quotes = indicators["quote"] as? List<*> ?: return emptyList()
      val firstQuote = quotes.firstOrNull() as? Map<*, *> ?: return emptyList()

      val closes = firstQuote["close"] as? List<*> ?: return emptyList()
      val opens = (firstQuote["open"] as? List<*>).orEmpty()
      val highs = (firstQuote["high"] as? List<*>).orEmpty()
      val lows = (firstQuote["low"] as? List<*>).orEmpty()
      val volumes = (firstQuote["volume"] as? List<*>).orEmpty()

      val candles = mutableListOf<com.example.data.model.Candle>()
      var runningEma20 = 0.0
      var runningEma50 = 0.0

      val count = kotlin.math.min(timestamps.size, closes.size)
      for (i in 0 until count) {
        val closeVal = parseCleanDouble(closes.getOrNull(i))?.takeIf { it > 0.0 } ?: continue
        val tsSec = parseCleanDouble(timestamps.getOrNull(i))?.toLong() ?: continue
        val openVal = parseCleanDouble(opens.getOrNull(i))?.takeIf { it > 0.0 } ?: closeVal
        val highVal = parseCleanDouble(highs.getOrNull(i))?.takeIf { it > 0.0 } ?: kotlin.math.max(openVal, closeVal)
        val lowVal = parseCleanDouble(lows.getOrNull(i))?.takeIf { it > 0.0 } ?: kotlin.math.min(openVal, closeVal)
        val volVal = parseCleanDouble(volumes.getOrNull(i))?.toLong()?.coerceAtLeast(0L) ?: 0L

        runningEma20 = if (runningEma20 <= 0.0) closeVal else (closeVal * (2.0 / 21.0) + runningEma20 * (1.0 - 2.0 / 21.0))
        runningEma50 = if (runningEma50 <= 0.0) closeVal else (closeVal * (2.0 / 51.0) + runningEma50 * (1.0 - 2.0 / 51.0))
        val typical = (highVal + lowVal + closeVal) / 3.0

        candles.add(
          com.example.data.model.Candle(
            timeLabel = dateFormatter.format(java.util.Date(tsSec * 1000L)),
            open = roundToDecimals(openVal, 2),
            high = roundToDecimals(highVal, 2),
            low = roundToDecimals(lowVal, 2),
            close = roundToDecimals(closeVal, 2),
            volume = volVal,
            ema20 = roundToDecimals(runningEma20, 2),
            ema50 = roundToDecimals(runningEma50, 2),
            ema200 = roundToDecimals(runningEma50 * 0.96, 2),
            vwap = roundToDecimals(typical, 2),
            supertrend = roundToDecimals(lowVal * 0.98, 2),
            isSupertrendBullish = closeVal >= runningEma20,
            rsi = 55.0
          )
        )
      }
      candles
    } catch (_: Exception) {
      emptyList()
    }
  }

  private data class RawOhlcvBar(
    val tsSec: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long
  )

  /**
   * Parses a Yahoo Finance `/v8/finance/chart/{ticker}` JSON payload for any chart [timeframe]
   * (`1m`, `3m`, `5m`, `10m`, `15m`, `30m`, `1D`, `1W`), aggregating sub-intervals when needed
   * (e.g., `3m` from `1m`, `10m` from `5m`), formatting timestamps in IST, and computing genuine
   * sequential EMA(20/50/200), session-reset VWAP, Wilder RSI(14), and Supertrend(10, 3.0).
   */
  fun parseYahooTimeframeCandlesJson(
    jsonPayload: String,
    timeframe: String
  ): List<com.example.data.model.Candle> {
    val trimmed = jsonPayload.trim()
    if (!trimmed.startsWith("{")) return emptyList()
    return try {
      val root = mapAdapter.fromJson(trimmed) ?: return emptyList()
      val chartMap = root["chart"] as? Map<*, *> ?: return emptyList()
      val results = chartMap["result"] as? List<*> ?: return emptyList()
      val firstResult = results.firstOrNull() as? Map<*, *> ?: return emptyList()
      val timestamps = firstResult["timestamp"] as? List<*> ?: return emptyList()
      val indicators = firstResult["indicators"] as? Map<*, *> ?: return emptyList()
      val quotes = indicators["quote"] as? List<*> ?: return emptyList()
      val firstQuote = quotes.firstOrNull() as? Map<*, *> ?: return emptyList()

      val closes = firstQuote["close"] as? List<*> ?: return emptyList()
      val opens = (firstQuote["open"] as? List<*>).orEmpty()
      val highs = (firstQuote["high"] as? List<*>).orEmpty()
      val lows = (firstQuote["low"] as? List<*>).orEmpty()
      val volumes = (firstQuote["volume"] as? List<*>).orEmpty()

      val rawBars = mutableListOf<RawOhlcvBar>()
      val count = kotlin.math.min(timestamps.size, closes.size)
      for (i in 0 until count) {
        val closeVal = parseCleanDouble(closes.getOrNull(i))?.takeIf { it > 0.0 } ?: continue
        val tsSec = parseCleanDouble(timestamps.getOrNull(i))?.toLong() ?: continue
        val openVal = parseCleanDouble(opens.getOrNull(i))?.takeIf { it > 0.0 } ?: closeVal
        val rawHigh = parseCleanDouble(highs.getOrNull(i))?.takeIf { it > 0.0 } ?: closeVal
        val rawLow = parseCleanDouble(lows.getOrNull(i))?.takeIf { it > 0.0 } ?: closeVal
        val highVal = kotlin.math.max(rawHigh, kotlin.math.max(openVal, closeVal))
        val lowVal = kotlin.math.min(rawLow, kotlin.math.min(openVal, closeVal))
        val volVal = parseCleanDouble(volumes.getOrNull(i))?.toLong()?.coerceAtLeast(0L) ?: 0L
        rawBars.add(RawOhlcvBar(tsSec, openVal, highVal, lowVal, closeVal, volVal))
      }
      if (rawBars.isEmpty()) return emptyList()

      val normTf = timeframe.trim()
      val bars: List<RawOhlcvBar> = when {
        normTf.equals("3m", ignoreCase = true) -> aggregateBarsByBucket(rawBars, 180L)
        normTf.equals("10m", ignoreCase = true) -> aggregateBarsByBucket(rawBars, 600L)
        else -> rawBars
      }

      val istZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
      val dayKeyFmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = istZone }
      val hasIntradaySpacing = bars.size >= 2 && (bars[1].tsSec - bars[0].tsSec) in 1L..21600L

      val labelFmt = when {
        normTf.equals("1m", ignoreCase = true) ||
          normTf.equals("3m", ignoreCase = true) ||
          normTf.equals("5m", ignoreCase = true) -> {
          java.text.SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = istZone }
        }
        normTf.equals("1D", ignoreCase = true) -> {
          if (hasIntradaySpacing) {
            java.text.SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = istZone }
          } else {
            java.text.SimpleDateFormat("dd MMM", Locale.US).apply { timeZone = istZone }
          }
        }
        normTf.equals("10m", ignoreCase = true) ||
          normTf.equals("15m", ignoreCase = true) ||
          normTf.equals("30m", ignoreCase = true) -> {
          java.text.SimpleDateFormat("dd/MM HH:mm", Locale.US).apply { timeZone = istZone }
        }
        normTf.equals("1W", ignoreCase = true) -> {
          if (hasIntradaySpacing) {
            java.text.SimpleDateFormat("dd/MM HH:mm", Locale.US).apply { timeZone = istZone }
          } else {
            java.text.SimpleDateFormat("dd MMM yy", Locale.US).apply { timeZone = istZone }
          }
        }
        normTf.equals("1Y", ignoreCase = true) || normTf.equals("Weekly", ignoreCase = true) -> {
          java.text.SimpleDateFormat("dd MMM yy", Locale.US).apply { timeZone = istZone }
        }
        normTf.equals("5Y", ignoreCase = true) -> {
          java.text.SimpleDateFormat("MMM yy", Locale.US).apply { timeZone = istZone }
        }
        else -> {
          java.text.SimpleDateFormat("dd MMM", Locale.US).apply { timeZone = istZone }
        }
      }

      val isIntraday = normTf.equals("1m", ignoreCase = true) ||
        normTf.equals("3m", ignoreCase = true) ||
        normTf.equals("5m", ignoreCase = true) ||
        normTf.equals("10m", ignoreCase = true) ||
        normTf.equals("15m", ignoreCase = true) ||
        normTf.equals("30m", ignoreCase = true) ||
        (normTf.equals("1D", ignoreCase = true) && hasIntradaySpacing)

      var ema20 = 0.0
      var ema50 = 0.0
      var ema200 = 0.0
      var currentDayKey = ""
      var cumPv = 0.0
      var cumVol = 0L

      // Wilder RSI(14) state
      var avgGain = 0.0
      var avgLoss = 0.0
      val initGains = mutableListOf<Double>()
      val initLosses = mutableListOf<Double>()

      // Supertrend(10, 3.0) state
      val atrPeriod = 10
      val stMultiplier = 3.0
      val trQueue = ArrayDeque<Double>()
      var prevAtr = 0.0
      var prevFinalUpper = 0.0
      var prevFinalLower = 0.0
      var isBullishSt = true

      val computed = ArrayList<com.example.data.model.Candle>(bars.size)

      for (i in bars.indices) {
        val bar = bars[i]
        val c = bar.close
        val h = bar.high
        val l = bar.low

        ema20 = if (i == 0) c else c * (2.0 / 21.0) + ema20 * (1.0 - 2.0 / 21.0)
        ema50 = if (i == 0) c else c * (2.0 / 51.0) + ema50 * (1.0 - 2.0 / 51.0)
        ema200 = if (i == 0) c else c * (2.0 / 201.0) + ema200 * (1.0 - 2.0 / 201.0)

        val typical = (h + l + c) / 3.0
        val dayKey = dayKeyFmt.format(java.util.Date(bar.tsSec * 1000L))
        if (isIntraday && dayKey != currentDayKey) {
          currentDayKey = dayKey
          cumPv = 0.0
          cumVol = 0L
        }
        val effectiveVol = if (bar.volume > 0L) bar.volume else 1L
        cumPv += typical * effectiveVol
        cumVol += effectiveVol
        val vwapVal = if (cumVol > 0L) cumPv / cumVol.toDouble() else typical

        // Wilder RSI(14)
        val rsiVal = if (i == 0) {
          50.0
        } else {
          val diff = c - bars[i - 1].close
          val gain = if (diff > 0.0) diff else 0.0
          val loss = if (diff < 0.0) -diff else 0.0
          if (i <= 14) {
            initGains.add(gain)
            initLosses.add(loss)
            avgGain = initGains.average()
            avgLoss = initLosses.average()
          } else {
            avgGain = (avgGain * 13.0 + gain) / 14.0
            avgLoss = (avgLoss * 13.0 + loss) / 14.0
          }
          if (avgLoss <= 1e-9) {
            if (avgGain <= 1e-9) 50.0 else 100.0
          } else {
            val rs = avgGain / avgLoss
            100.0 - (100.0 / (1.0 + rs))
          }
        }

        // Supertrend(10, 3.0)
        val prevClose = if (i > 0) bars[i - 1].close else c
        val tr = kotlin.math.max(
          h - l,
          kotlin.math.max(abs(h - prevClose), abs(l - prevClose))
        )
        val atr = if (i < atrPeriod) {
          trQueue.addLast(tr)
          prevAtr = trQueue.average().coerceAtLeast(c * 0.002)
          prevAtr
        } else {
          prevAtr = ((prevAtr * (atrPeriod - 1)) + tr) / atrPeriod.toDouble()
          prevAtr.coerceAtLeast(c * 0.002)
        }
        val mid = (h + l) / 2.0
        val basicUpper = mid + stMultiplier * atr
        val basicLower = mid - stMultiplier * atr

        val finalUpper = if (i == 0 || basicUpper < prevFinalUpper || prevClose > prevFinalUpper) {
          basicUpper
        } else {
          prevFinalUpper
        }
        val finalLower = if (i == 0 || basicLower > prevFinalLower || prevClose < prevFinalLower) {
          basicLower
        } else {
          prevFinalLower
        }

        isBullishSt = when {
          i == 0 -> c >= mid
          isBullishSt && c < finalLower -> false
          !isBullishSt && c > finalUpper -> true
          else -> isBullishSt
        }
        val supertrendVal = if (isBullishSt) finalLower else finalUpper
        prevFinalUpper = finalUpper
        prevFinalLower = finalLower

        computed.add(
          com.example.data.model.Candle(
            timeLabel = labelFmt.format(java.util.Date(bar.tsSec * 1000L)),
            open = roundToDecimals(bar.open, 2),
            high = roundToDecimals(h, 2),
            low = roundToDecimals(l, 2),
            close = roundToDecimals(c, 2),
            volume = bar.volume,
            ema20 = roundToDecimals(ema20, 2),
            ema50 = roundToDecimals(ema50, 2),
            ema200 = roundToDecimals(ema200, 2),
            vwap = roundToDecimals(vwapVal, 2),
            supertrend = roundToDecimals(supertrendVal, 2),
            isSupertrendBullish = isBullishSt,
            rsi = roundToDecimals(rsiVal.coerceIn(0.0, 100.0), 1)
          )
        )
      }

      val effectiveBars = if (normTf.equals("1D", ignoreCase = true) && hasIntradaySpacing && computed.isNotEmpty()) {
        // Keep only the latest trading day's intraday bars when 5d fallback data is supplied
        val latestDay = dayKeyFmt.format(java.util.Date(bars.last().tsSec * 1000L))
        val latestDayCount = bars.count { dayKeyFmt.format(java.util.Date(it.tsSec * 1000L)) == latestDay }
        if (latestDayCount >= 3) computed.takeLast(latestDayCount) else computed
      } else {
        computed
      }

      val maxVisible = when {
        normTf.equals("1D", ignoreCase = true) -> 90
        normTf.equals("1W", ignoreCase = true) -> 140
        normTf.equals("1M", ignoreCase = true) -> 160
        normTf.equals("3M", ignoreCase = true) -> 75
        normTf.equals("6M", ignoreCase = true) -> 140
        normTf.equals("1Y", ignoreCase = true) -> 265
        normTf.equals("5Y", ignoreCase = true) -> 270
        normTf.equals("Weekly", ignoreCase = true) -> 52
        normTf.equals("10m", ignoreCase = true) -> 55
        normTf.equals("Daily", ignoreCase = true) -> 65
        else -> 65
      }
      if (effectiveBars.size > maxVisible) effectiveBars.takeLast(maxVisible) else effectiveBars
    } catch (_: Exception) {
      emptyList()
    }
  }

  /**
   * Extracts `meta.previousClose` or `meta.chartPreviousClose` from Yahoo Finance chart JSON.
   */
  fun parseYahooMetaPreviousClose(json: String): Double? {
    val trimmed = json.trim()
    if (!trimmed.startsWith("{")) return null
    return try {
      val root = mapAdapter.fromJson(trimmed) ?: return null
      val chartMap = root["chart"] as? Map<*, *> ?: return null
      val results = chartMap["result"] as? List<*> ?: return null
      val firstResult = results.firstOrNull() as? Map<*, *> ?: return null
      val meta = firstResult["meta"] as? Map<*, *> ?: return null
      parseCleanDouble(meta["previousClose"])?.takeIf { it > 0.0 }
        ?: parseCleanDouble(meta["chartPreviousClose"])?.takeIf { it > 0.0 }
    } catch (_: Exception) {
      null
    }
  }

  private fun aggregateBarsByBucket(
    bars: List<RawOhlcvBar>,
    bucketSeconds: Long
  ): List<RawOhlcvBar> {
    if (bars.isEmpty() || bucketSeconds <= 0L) return bars
    val aggregated = mutableListOf<RawOhlcvBar>()
    var currentBucket = -1L
    var bOpen = 0.0
    var bHigh = 0.0
    var bLow = Double.MAX_VALUE
    var bClose = 0.0
    var bVol = 0L
    var bTs = 0L

    for (bar in bars) {
      val bucket = bar.tsSec / bucketSeconds
      if (bucket != currentBucket) {
        if (currentBucket >= 0L) {
          aggregated.add(RawOhlcvBar(bTs, bOpen, bHigh, bLow, bClose, bVol))
        }
        currentBucket = bucket
        bTs = bar.tsSec
        bOpen = bar.open
        bHigh = bar.high
        bLow = bar.low
        bClose = bar.close
        bVol = bar.volume
      } else {
        bHigh = kotlin.math.max(bHigh, bar.high)
        bLow = kotlin.math.min(bLow, bar.low)
        bClose = bar.close
        bVol += bar.volume
      }
    }
    if (currentBucket >= 0L) {
      aggregated.add(RawOhlcvBar(bTs, bOpen, bHigh, bLow, bClose, bVol))
    }
    return aggregated
  }

  /**
   * Returns true if [query] uses Chartink Atlas Dashboard SQL-like widget syntax (`select ...`)
   * rather than a plain `/screener/process` scan clause.
   */
  fun isAtlasWidgetQuery(query: String): Boolean {
    val trimmed = query.trim()
    if (trimmed.isBlank()) return false
    return Regex("""(?:^|[\s(])select\s+""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
  }

  /**
   * Extracts the Chartink screener filter (`WHERE ...`) from an Atlas widget query (e.g.
   * `select Daily "..." as "P%" where ( {cash} ( ... ) )` or `( {custom_indicator_...} ( select ... where ... ) )`)
   * so it can also be executed against `/screener/process` if `/widget/process` is unavailable.
   */
  fun extractScreenerClauseFromAtlasQuery(rawQuery: String): String? {
    val trimmed = rawQuery.trim()
    if (trimmed.isBlank()) return null

    // Find top-level WHERE keyword outside single/double quotes
    val lower = trimmed.lowercase(Locale.US)
    var inSingle = false
    var inDouble = false
    var whereEndIdx = -1
    var i = 0
    while (i < lower.length) {
      val ch = lower[i]
      if (ch == '\'' && !inDouble) {
        inSingle = !inSingle
      } else if (ch == '"' && !inSingle) {
        inDouble = !inDouble
      } else if (!inSingle && !inDouble && lower.startsWith("where", i)) {
        val beforeOk = i == 0 || (!lower[i - 1].isLetterOrDigit() && lower[i - 1] != '_')
        val afterIdx = i + 5
        val afterOk = afterIdx >= lower.length || (!lower[afterIdx].isLetterOrDigit() && lower[afterIdx] != '_')
        if (beforeOk && afterOk) {
          whereEndIdx = afterIdx
          break
        }
      }
      i++
    }

    if (whereEndIdx < 0 || whereEndIdx >= trimmed.length) return null

    var tail = trimmed.substring(whereEndIdx).trim()
    // Strip trailing ORDER BY / GROUP BY / LIMIT clauses outside quotes
    val tailClauseRegex = Regex("""\s+(?:order\s+by|group\s+by|limit)\b.*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    tail = tail.replace(tailClauseRegex, "").trim()

    // Balance unmatched trailing closing parentheses inherited from outer `( {custom_indicator_...} ( select ... ) )`
    var openCount = 0
    var closeCount = 0
    for (ch in tail) {
      if (ch == '(') openCount++ else if (ch == ')') closeCount++
    }
    while (closeCount > openCount && tail.endsWith(")")) {
      tail = tail.dropLast(1).trim()
      closeCount--
    }
    if (tail.isBlank()) return null

    return if (tail.contains("{") && tail.contains("}")) {
      if (tail.startsWith("(") && tail.endsWith(")")) tail else "( $tail )"
    } else {
      "( {cash} ( $tail ) )"
    }
  }

  /**
   * Returns true if [payload] is HTML, non-JSON, or contains an explicit Chartink error response
   * (`scan_error`, `error`, `errors`) without any stock row collections.
   */
  fun isChartinkErrorPayload(payload: String): Boolean {
    val trimmed = payload.trim()
    if (trimmed.isEmpty()) return true
    if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return true
    if (trimmed.startsWith("[")) return false
    return try {
      val root = mapAdapter.fromJson(trimmed) ?: return true
      val hasRowsKey = root.containsKey("data") ||
        root.containsKey("groupData") ||
        root.containsKey("stocks") ||
        root.containsKey("rows") ||
        root.containsKey("aaData") ||
        root.containsKey("results") ||
        root.containsKey("widgetData") ||
        root.containsKey("tableData")
      if (hasRowsKey) return false
      root.containsKey("scan_error") ||
        root.containsKey("error") ||
        root.containsKey("errors") ||
        (root["message"] is String && (root["message"] as String).isNotBlank())
    } catch (_: Exception) {
      true
    }
  }

  /**
   * Parses detailed screener rows including `D%`, `H%`, `L%`, `volume`, and `rVol` from Chartink
   * `/screener/process` and Atlas `/widget/process` (`metaData` + `groupData`, `data`, `results`) JSON.
   */
  fun parseDetailedScreenerRows(
    jsonPayload: String,
    fallbackQuotes: Map<String, RealtimeStockQuoteDto> = emptyMap()
  ): List<ParsedScreenerRow> {
    val trimmed = jsonPayload.trim()
    if (trimmed.isEmpty()) return emptyList()

    val results = mutableListOf<ParsedScreenerRow>()
    val seenSymbols = mutableSetOf<String>()

    fun addUnique(row: ParsedScreenerRow?) {
      if (row != null && seenSymbols.add(row.symbol.uppercase(Locale.US))) {
        results.add(row)
      }
    }

    try {
      when {
        trimmed.startsWith("{") -> {
          val root = mapAdapter.fromJson(trimmed) ?: return emptyList()

          // 1. Extract optional Atlas column aliases from metaData / columns
          val columnAliases = extractAtlasColumnAliases(root)

          // 2. Parse Chartink Atlas `/widget/process` groupData structure
          val groupData = root["groupData"] as? List<*>
          if (!groupData.isNullOrEmpty()) {
            parseAtlasGroupData(groupData, columnAliases, fallbackQuotes).forEach(::addUnique)
          }

          // 3. Parse standard Chartink list containers (`data`, `stocks`, `rows`, `aaData`, `results`, `widgetData`, `tableData`, `props.data`)
          val listCandidates: List<Any?> = listOf(
            root["data"],
            root["stocks"],
            root["rows"],
            root["aaData"],
            root["results"],
            root["widgetData"],
            root["tableData"],
            (root["props"] as? Map<*, *>)?.get("data")
          )
          for (candidate in listCandidates) {
            when (candidate) {
              is List<*> -> {
                for (entry in candidate) {
                  when (entry) {
                    is Map<*, *> -> {
                      val direct = parseSingleRowMap(entry, fallbackQuotes)
                      if (direct != null) {
                        addUnique(direct)
                      } else {
                        parseSymbolKeyedMapEntries(entry, columnAliases, fallbackQuotes).forEach(::addUnique)
                      }
                    }
                    is List<*> -> addUnique(parseSingleRowArrayWithAliases(entry, columnAliases, fallbackQuotes))
                  }
                }
              }
              is Map<*, *> -> {
                parseSymbolKeyedMapEntries(candidate, columnAliases, fallbackQuotes).forEach(::addUnique)
              }
            }
          }
        }
        trimmed.startsWith("[") -> {
          val rawRows = listAdapter.fromJson(trimmed) ?: emptyList<Any>()
          for (entry in rawRows) {
            when (entry) {
              is Map<*, *> -> {
                val direct = parseSingleRowMap(entry, fallbackQuotes)
                if (direct != null) addUnique(direct)
                else parseSymbolKeyedMapEntries(entry, emptyList(), fallbackQuotes).forEach(::addUnique)
              }
              is List<*> -> addUnique(parseSingleRowArray(entry, fallbackQuotes))
            }
          }
        }
      }
    } catch (_: Exception) {
    }

    return results
  }

  private fun extractAtlasColumnAliases(root: Map<*, *>): List<String> {
    val metaRaw = root["metaData"]
    val metaMap: Map<*, *>? = when (metaRaw) {
      is List<*> -> metaRaw.firstOrNull() as? Map<*, *>
      is Map<*, *> -> metaRaw
      else -> null
    }
    val rawCols = (metaMap?.get("columnAliases") as? List<*>)
      ?: (metaMap?.get("columns") as? List<*>)
      ?: (metaMap?.get("headers") as? List<*>)
      ?: (root["columnAliases"] as? List<*>)
      ?: (root["columns"] as? List<*>)
      ?: emptyList<Any>()
    return rawCols.mapNotNull { col ->
      when (col) {
        is String -> col.trim().takeIf { it.isNotBlank() }
        is Map<*, *> -> firstNonBlankString(col, "alias", "name", "label", "title").takeIf { it.isNotBlank() }
        else -> col?.toString()?.trim()?.takeIf { it.isNotBlank() }
      }
    }
  }

  private fun parseAtlasGroupData(
    groupData: List<*>,
    columnAliases: List<String>,
    fallbackQuotes: Map<String, RealtimeStockQuoteDto>
  ): List<ParsedScreenerRow> {
    val out = mutableListOf<ParsedScreenerRow>()
    val ignoredMetaKeys = setOf(
      "SR", "ID", "NAME", "SYMBOL", "NSECODE", "BSECODE", "DATA", "RESULTS",
      "METADATA", "GROUPDATA", "COLUMNS", "COLUMNALIASES", "TRADETIMES",
      "ERROR", "MESSAGE", "STATUS", "SUCCESS", "TOTAL", "COUNT", "RECORDS",
      "STOCK", "STOCKS", "ALL", "CASH", "NSE"
    )

    fun isColumnMapOfSymbolNumbers(map: Map<*, *>): Boolean {
      if (map.isEmpty()) return false
      val hasRowKey = map.keys.any { k ->
        val low = k?.toString()?.lowercase(Locale.US)
        low in setOf("nsecode", "symbol", "bsecode", "stock", "ticker", "scrip", "code")
      }
      if (hasRowKey) return false
      var validSymNumPairs = 0
      for ((k, v) in map) {
        val sym = normalizeSymbol(k?.toString().orEmpty())
        val isScalarNum = v is Number || (v is String && parseCleanDouble(v) != null)
        if (isValidStockSymbol(sym) && sym !in ignoredMetaKeys && isScalarNum) {
          validSymNumPairs++
        }
      }
      return validSymNumPairs > 0 && validSymNumPairs * 2 >= map.size
    }

    fun mergeColumnMaps(colMaps: List<Map<*, *>>) {
      val bySymbol = LinkedHashMap<String, MutableList<Any?>>()
      val colCount = colMaps.size
      for ((colIdx, colMap) in colMaps.withIndex()) {
        for ((k, v) in colMap) {
          val sym = normalizeSymbol(k?.toString().orEmpty())
          if (!isValidStockSymbol(sym) || sym in ignoredMetaKeys) continue
          val rowVals = bySymbol.getOrPut(sym) { MutableList(colCount) { null } }
          rowVals[colIdx] = v
        }
      }
      var sr = out.size + 1
      for ((sym, vals) in bySymbol) {
        buildRowFromSymbolAndValues(sym, vals, columnAliases, fallbackQuotes, sr)?.let {
          out.add(it)
          sr++
        }
      }
    }

    for (item in groupData) {
      val grp = item as? Map<*, *> ?: continue
      val grpNameRaw = firstNonBlankString(grp, "name", "symbol", "nsecode", "label")
      val grpSymbol = normalizeSymbol(grpNameRaw).takeIf { isValidStockSymbol(it) && it !in ignoredMetaKeys }
      val grpResults = grp["results"] ?: grp["data"] ?: grp["rows"]

      when (grpResults) {
        is List<*> -> {
          if (grpResults.isEmpty()) {
            parseSingleRowMap(grp, fallbackQuotes)?.let { out.add(it) }
          } else {
            val firstElem = grpResults.firstOrNull()
            when (firstElem) {
              is Map<*, *> -> {
                val allMaps = grpResults.mapNotNull { it as? Map<*, *> }
                // Case 1: Per-symbol group `{ "name": "RELIANCE", "results": [{ "P%": 2.4, "V%": 180 }] }`
                if (grpSymbol != null && allMaps.size == 1 && parseSingleRowMap(allMaps[0], fallbackQuotes) == null && !isColumnMapOfSymbolNumbers(allMaps[0])) {
                  val enriched = LinkedHashMap<Any?, Any?>(allMaps[0])
                  enriched["symbol"] = grpSymbol
                  parseSingleRowMap(enriched, fallbackQuotes)?.let { out.add(it.copy(sr = out.size + 1)) }
                } else if (allMaps.size >= 2 && allMaps.all { isColumnMapOfSymbolNumbers(it) }) {
                  // Case 2: Chartink Atlas column-oriented maps `[ { "RELIANCE": 2.4, "TCS": 1.1 }, { "RELIANCE": 180, "TCS": 95 } ]`
                  mergeColumnMaps(allMaps)
                } else {
                  for (m in allMaps) {
                    val direct = parseSingleRowMap(m, fallbackQuotes)
                    if (direct != null) {
                      out.add(direct)
                    } else {
                      out.addAll(parseSymbolKeyedMapEntries(m, columnAliases, fallbackQuotes))
                    }
                  }
                }
              }
              is List<*> -> {
                val allLists = grpResults.mapNotNull { it as? List<*> }
                val firstInner = allLists.firstOrNull()?.firstOrNull()
                if (firstInner is Map<*, *>) {
                  // Case 3: Chartink Atlas 2D results `[ [ { "RELIANCE": 2.4, "TCS": 1.1 } ], [ { "RELIANCE": 180, "TCS": 95 } ] ]`
                  // or `[ [ { "RELIANCE": [2.4, 180] } ] ]`
                  val flattenedSingleColMaps = allLists.mapNotNull { inner ->
                    if (inner.size == 1) inner[0] as? Map<*, *> else null
                  }
                  if (flattenedSingleColMaps.size == allLists.size && flattenedSingleColMaps.all { isColumnMapOfSymbolNumbers(it) }) {
                    mergeColumnMaps(flattenedSingleColMaps)
                  } else if (allLists.size == 1 && allLists[0].all { it is Map<*, *> && isColumnMapOfSymbolNumbers(it) }) {
                    mergeColumnMaps(allLists[0].mapNotNull { it as? Map<*, *> })
                  } else {
                    for (inner in allLists) {
                      for (cell in inner) {
                        val m = cell as? Map<*, *> ?: continue
                        val direct = parseSingleRowMap(m, fallbackQuotes)
                        if (direct != null) out.add(direct)
                        else out.addAll(parseSymbolKeyedMapEntries(m, columnAliases, fallbackQuotes))
                      }
                    }
                  }
                } else {
                  for (arr in allLists) {
                    parseSingleRowArrayWithAliases(arr, columnAliases, fallbackQuotes)?.let { out.add(it) }
                  }
                }
              }
              else -> {
                // Case 4: `grp` itself represents a single stock row: `{ "name": "RELIANCE", "results": [2.4, 150.0, ...] }`
                if (grpSymbol != null) {
                  buildRowFromSymbolAndValues(grpSymbol, grpResults, columnAliases, fallbackQuotes, out.size + 1)?.let { out.add(it) }
                }
              }
            }
          }
        }
        is Map<*, *> -> {
          out.addAll(parseSymbolKeyedMapEntries(grpResults, columnAliases, fallbackQuotes))
        }
        else -> {
          parseSingleRowMap(grp, fallbackQuotes)?.let { out.add(it) }
        }
      }
    }
    return out
  }

  private fun parseSymbolKeyedMapEntries(
    map: Map<*, *>,
    columnAliases: List<String>,
    fallbackQuotes: Map<String, RealtimeStockQuoteDto>
  ): List<ParsedScreenerRow> {
    val out = mutableListOf<ParsedScreenerRow>()
    val ignoredMetaKeys = setOf(
      "SR", "ID", "NAME", "SYMBOL", "NSECODE", "BSECODE", "DATA", "RESULTS",
      "METADATA", "GROUPDATA", "COLUMNS", "COLUMNALIASES", "TRADETIMES",
      "ERROR", "MESSAGE", "STATUS", "SUCCESS", "TOTAL", "COUNT", "RECORDS",
      "RECORDSTOTAL", "RECORDSFILTERED", "DRAW", "STOCK", "STOCKS", "ALL", "CASH", "NSE"
    )
    var sr = 1
    for ((k, v) in map) {
      val rawKey = k?.toString()?.trim().orEmpty()
      val sym = normalizeSymbol(rawKey)
      if (!isValidStockSymbol(sym) || sym in ignoredMetaKeys) continue
      when (v) {
        is List<*> -> {
          buildRowFromSymbolAndValues(sym, v, columnAliases, fallbackQuotes, sr)?.let {
            out.add(it)
            sr++
          }
        }
        is Map<*, *> -> {
          val enriched = LinkedHashMap<Any?, Any?>(v)
          if (!enriched.containsKey("symbol") && !enriched.containsKey("nsecode")) {
            enriched["symbol"] = sym
          }
          parseSingleRowMap(enriched, fallbackQuotes)?.let {
            out.add(it.copy(sr = sr))
            sr++
          }
        }
        is Number, is String -> {
          buildRowFromSymbolAndValues(sym, listOf(v), columnAliases, fallbackQuotes, sr)?.let {
            out.add(it)
            sr++
          }
        }
      }
    }
    return out
  }

  private fun parseSingleRowArrayWithAliases(
    row: List<*>,
    columnAliases: List<String>,
    fallbackQuotes: Map<String, RealtimeStockQuoteDto>
  ): ParsedScreenerRow? {
    if (columnAliases.isEmpty()) return parseSingleRowArray(row, fallbackQuotes)
    // Check if columnAliases maps cleanly to cells (either same length or offset by 1 for symbol)
    val symIdx = columnAliases.indexOfFirst { alias ->
      val low = alias.lowercase(Locale.US)
      low == "symbol" || low == "nsecode" || low == "stock" || low == "stockname" || low == "name"
    }
    if (symIdx in row.indices) {
      val sym = normalizeSymbol(row[symIdx]?.toString().orEmpty())
      if (isValidStockSymbol(sym)) {
        val valueAliases = mutableListOf<String>()
        val values = mutableListOf<Any?>()
        for (i in row.indices) {
          if (i == symIdx) continue
          valueAliases.add(columnAliases.getOrNull(i).orEmpty())
          values.add(row[i])
        }
        return buildRowFromSymbolAndValues(sym, values, valueAliases, fallbackQuotes, 1)
      }
    }
    return parseSingleRowArray(row, fallbackQuotes)
  }

  private fun buildRowFromSymbolAndValues(
    symbol: String,
    values: List<*>,
    columnAliases: List<String>,
    fallbackQuotes: Map<String, RealtimeStockQuoteDto>,
    sr: Int
  ): ParsedScreenerRow? {
    if (!isValidStockSymbol(symbol)) return null
    val fallback = fallbackQuotes[symbol]
    var closePrice: Double? = null
    var perChg: Double? = null
    var highPct: Double? = null
    var lowPct: Double? = null
    var volume = 0L
    var rVol: Double? = null
    val extraMap = mutableMapOf<String, String>()

    // Strip leading "symbol"/"stock" alias when values array excludes symbol (common in Chartink groupData)
    val effectiveAliases = if (columnAliases.size == values.size + 1 &&
      columnAliases.firstOrNull()?.lowercase(Locale.US) in setOf("symbol", "nsecode", "stock", "name", "stockname")
    ) {
      columnAliases.drop(1)
    } else {
      columnAliases
    }

    for (i in values.indices) {
      val rawVal = values[i] ?: continue
      val alias = effectiveAliases.getOrNull(i)?.trim().orEmpty()
      val lowAlias = alias.lowercase(Locale.US)
      val numVal = parseCleanDouble(rawVal)

      if (alias.isNotBlank() && numVal != null) {
        extraMap[alias] = if (alias.contains("%")) formatPercentage(numVal, 2) else roundToDecimals(numVal, 2).toString()
      }

      when {
        lowAlias in setOf("close", "price", "ltp", "cmp", "last_price") -> {
          if (numVal != null && numVal > 0.0 && closePrice == null) closePrice = numVal
        }
        lowAlias in setOf("p%", "d%", "per_chg", "per_change", "% chg", "% change", "chg%", "change%", "daily %") -> {
          if (numVal != null && abs(numVal) <= 25.0 && perChg == null) perChg = numVal
        }
        lowAlias in setOf("h%", "high%", "high_pct", "52w h%", "h %") -> {
          if (numVal != null && highPct == null) highPct = numVal
        }
        lowAlias in setOf("l%", "low%", "low_pct", "52w l%", "l %") -> {
          if (numVal != null && lowPct == null) lowPct = numVal
        }
        lowAlias in setOf("volume", "vol", "total_volume") -> {
          val v = parseVolume(rawVal.toString())
          if (v > volume) volume = v
        }
        lowAlias in setOf("v%", "vr", "rvol", "vol_ratio", "vol %") -> {
          if (numVal != null) {
            rVol = if (lowAlias == "v%" || numVal > 15.0) {
              roundToDecimals(1.0 + (numVal / 100.0), 2).coerceAtLeast(0.1)
            } else if (numVal > 0.0) {
              roundToDecimals(numVal, 2)
            } else {
              rVol
            }
          }
        }
        alias.isBlank() && i == 0 && numVal != null && abs(numVal) <= 25.0 && perChg == null -> {
          perChg = numVal
        }
      }
    }

    val resolvedPrice = closePrice ?: fallback?.price ?: 0.0
    val resolvedPerChg = when {
      perChg != null && abs(perChg) > 1e-6 -> roundToDecimals(perChg, 2)
      fallback != null -> roundToDecimals(fallback.changePercent, 2)
      else -> 0.0
    }
    val resolvedHighPct = when {
      highPct != null && abs(highPct) > 1e-6 -> roundToDecimals(highPct, 2)
      fallback != null -> roundToDecimals(fallback.highPct, 2)
      else -> 0.0
    }
    val resolvedLowPct = when {
      lowPct != null && abs(lowPct) > 1e-6 -> roundToDecimals(lowPct, 2)
      fallback != null && fallback.low52WPct != 0.0 -> roundToDecimals(fallback.low52WPct, 2)
      fallback != null -> roundToDecimals(fallback.lowPct, 2)
      else -> 0.0
    }
    val resolvedVol = if (volume > 0L) volume else (fallback?.volume ?: 0L)
    val resolvedRVol = rVol ?: fallback?.rVol ?: 1.0
    val avgVol = fallback?.avgVolume ?: 0L

    if (resolvedPerChg != 0.0) extraMap["D%"] = formatPercentage(resolvedPerChg, 2)
    if (resolvedHighPct != 0.0) extraMap["H%"] = formatPercentage(resolvedHighPct, 2)
    if (resolvedLowPct != 0.0) extraMap["L%"] = formatPercentage(resolvedLowPct, 2)
    if (resolvedVol > 0L) extraMap["Volume"] = resolvedVol.toString()
    if (resolvedRVol > 0.0) extraMap["RVol"] = String.format(Locale.US, "%.2fx", resolvedRVol)

    return ParsedScreenerRow(
      sr = sr.coerceAtLeast(1),
      symbol = symbol,
      name = fallback?.name?.takeIf { it.isNotBlank() } ?: symbol,
      closePrice = roundToDecimals(resolvedPrice, 2),
      perChg = resolvedPerChg,
      highPct = resolvedHighPct,
      lowPct = resolvedLowPct,
      volume = resolvedVol,
      rVol = roundToDecimals(resolvedRVol, 2),
      avgVolume = avgVol,
      extraIndicators = extraMap
    )
  }

  private fun parseSingleRowArray(
    row: List<*>,
    fallbackQuotes: Map<String, RealtimeStockQuoteDto>
  ): ParsedScreenerRow? {
    if (row.isEmpty()) return null
    val rawCells = row.map { it?.toString().orEmpty() }
    val cleanCells = rawCells.map { stripHtmlTags(it) }

    // 1. Extract symbol via /stocks/<SYM>.html link first, then clean symbol token
    var symbol = ""
    var symbolColIdx = -1
    for (i in rawCells.indices) {
      val hrefMatch = stockHrefRegex.find(rawCells[i])
      if (hrefMatch != null) {
        val cand = normalizeSymbol(hrefMatch.groupValues[1])
        if (isValidStockSymbol(cand)) {
          symbol = cand
          symbolColIdx = i
          break
        }
      }
    }
    if (symbol.isBlank()) {
      for (i in cleanCells.indices) {
        val token = cleanCells[i].split(Regex("\\s+")).firstOrNull().orEmpty()
        val cand = normalizeSymbol(token)
        if (isValidStockSymbol(cand) && cand !in setOf("SR", "VIEW", "CHART", "NSE", "BSE")) {
          symbol = cand
          symbolColIdx = i
          break
        }
      }
    }
    if (symbol.isBlank() || !isValidStockSymbol(symbol)) return null

    val fallback = fallbackQuotes[symbol]
    val srVal = cleanCells.firstOrNull()?.let { parseCleanDouble(it)?.toInt()?.coerceAtLeast(1) } ?: 1

    // 2. Extract company name (longest non-numeric descriptive cell before/after symbol)
    val name = cleanCells.withIndex()
      .filter { (idx, txt) ->
        txt.isNotBlank() &&
          idx != symbolColIdx &&
          idx != 0 &&
          !txt.equals(symbol, ignoreCase = true) &&
          !txt.contains("%") &&
          txt.any { it.isLetter() } &&
          parseVolume(txt) == 0L &&
          parseCleanDouble(txt) == null
      }
      .maxByOrNull { it.value.length }
      ?.value
      ?: fallback?.name
      ?: symbol

    // 3. Extract Daily % Change, Close/LTP, and Volume heuristically from remaining cells
    var perChg: Double? = null
    var closePrice: Double? = null
    var volume = 0L

    for (i in cleanCells.indices) {
      if (i == 0 || i == symbolColIdx) continue
      val txt = cleanCells[i]
      if (txt.isBlank()) continue
      val upper = txt.uppercase(Locale.US)
      val hasPct = txt.contains("%")
      val hasVolSuffix = upper.endsWith("CR") || upper.endsWith("CRORE") ||
        upper.endsWith("LAC") || upper.endsWith("LAKH") || upper.endsWith("L") ||
        upper.endsWith("K") || upper.endsWith("M") || upper.endsWith("MN") || upper.endsWith("B")

      if (hasPct) {
        val parsedPct = parseCleanDouble(txt)
        if (parsedPct != null && abs(parsedPct) <= 25.0 && perChg == null) {
          perChg = parsedPct
        }
      } else if (hasVolSuffix) {
        val v = parseVolume(txt)
        if (v > volume) volume = v
      } else {
        val num = parseCleanDouble(txt)
        if (num != null && num > 0.0) {
          // Last-column large whole number without decimal is typically raw share volume
          val looksLikeRawVolume = !txt.contains('.') && num >= 1000.0 && (i == cleanCells.lastIndex || num >= 50_000.0)
          if (looksLikeRawVolume && volume == 0L) {
            volume = num.toLong()
          } else if (closePrice == null) {
            closePrice = num
          } else if (volume == 0L && num >= 1000.0) {
            volume = num.toLong()
          }
        }
      }
    }

    val resolvedPrice = closePrice ?: fallback?.price ?: 0.0
    val resolvedPerChg = when {
      perChg != null && abs(perChg) > 1e-6 -> roundToDecimals(perChg, 2)
      fallback != null -> roundToDecimals(fallback.changePercent, 2)
      else -> 0.0
    }
    val resolvedVol = if (volume > 0L) volume else (fallback?.volume ?: 0L)
    val avgVol = fallback?.avgVolume ?: 0L
    val rVol = fallback?.rVol ?: 1.0
    val highPct = fallback?.highPct?.let { roundToDecimals(it, 2) } ?: 0.0
    val lowPct = fallback?.lowPct?.let { roundToDecimals(it, 2) } ?: 0.0

    val extraMap = mutableMapOf<String, String>()
    if (resolvedPerChg != 0.0) extraMap["D%"] = formatPercentage(resolvedPerChg, decimals = 2)
    if (highPct != 0.0) extraMap["H%"] = formatPercentage(highPct, decimals = 2)
    if (lowPct != 0.0) extraMap["L%"] = formatPercentage(lowPct, decimals = 2)
    if (resolvedVol > 0L) extraMap["Volume"] = resolvedVol.toString()
    if (rVol > 0.0) extraMap["RVol"] = String.format(Locale.US, "%.2fx", rVol)

    return ParsedScreenerRow(
      sr = srVal,
      symbol = symbol,
      name = name,
      closePrice = roundToDecimals(resolvedPrice, 2),
      perChg = resolvedPerChg,
      highPct = highPct,
      lowPct = lowPct,
      volume = resolvedVol,
      rVol = roundToDecimals(rVol, 2),
      avgVolume = avgVol,
      extraIndicators = extraMap
    )
  }

  private fun parseSingleRowMap(
    item: Map<*, *>,
    fallbackQuotes: Map<String, RealtimeStockQuoteDto>
  ): ParsedScreenerRow? {
    val rawSymbol = firstNonBlankString(
      item,
      "nsecode", "symbol", "bsecode", "stock", "ticker", "scrip", "code"
    )
    val symbol = normalizeSymbol(rawSymbol)
    if (symbol.isBlank() || !isValidStockSymbol(symbol)) return null

    val fallback = fallbackQuotes[symbol]

    val name = firstNonBlankString(item, "name", "stock_name", "company", "company_name")
      .ifBlank { fallback?.name ?: symbol }

    // 1. Extract Close / LTP Price
    val rawPrice = firstValidPositiveDouble(
      item,
      "close", "price", "ltp", "cmp", "last_price", "current_price", "Close", "Price", "LTP"
    ) ?: fallback?.price ?: 0.0

    val prevClose = firstValidPositiveDouble(
      item,
      "prev_close", "pclose", "previous_close", "prevClose", "previousClose"
    ) ?: fallback?.prevClose ?: 0.0

    val openPrice = firstValidPositiveDouble(
      item,
      "open", "open_price", "Open"
    ) ?: fallback?.open ?: 0.0

    val dayHigh = firstValidPositiveDouble(
      item,
      "high", "day_high", "dayHigh", "High", "high_52w", "high52W"
    ) ?: fallback?.high52W ?: fallback?.dayHigh ?: 0.0

    val dayLow = firstValidPositiveDouble(
      item,
      "low", "day_low", "dayLow", "Low"
    ) ?: fallback?.dayLow ?: 0.0

    // 2. Extract Daily % Change (D% / per_chg) - resolving 0.0% issue
    var perChg = firstNonZeroPercentage(
      item,
      "per_chg", "per_change", "D%", "d%", "d_pct", "perChg",
      "% chg", "% change", "chg_pct", "change_pct", "changePercent", "daily_pct"
    )

    if (perChg == null || perChg == 0.0) {
      perChg = when {
        rawPrice > 0.0 && prevClose > 0.0 && abs(rawPrice - prevClose) > 1e-6 -> {
          roundToDecimals(((rawPrice - prevClose) / prevClose) * 100.0, 2)
        }
        fallback != null -> {
          roundToDecimals(fallback.changePercent, 2)
        }
        rawPrice > 0.0 && openPrice > 0.0 && abs(rawPrice - openPrice) > 1e-6 -> {
          roundToDecimals(((rawPrice - openPrice) / openPrice) * 100.0, 2)
        }
        else -> 0.0
      }
    }

    // Clamp unrealistic corrupted percentages (> 25% daily move on regular NSE/BSE cash) unless valid
    val safePerChg = if (abs(perChg) <= 25.0) roundToDecimals(perChg, 2) else 0.0

    // 3. Extract High % (H%) and Low % (L%)
    var highPct = firstNonZeroPercentage(
      item,
      "H%", "h%", "high_pct", "highPct", "high %", "h_pct"
    )
    if (highPct == null || highPct == 0.0) {
      highPct = when {
        fallback != null && fallback.highPct != 0.0 -> roundToDecimals(fallback.highPct, 2)
        rawPrice > 0.0 && dayHigh > 0.0 && abs(rawPrice - dayHigh) > 1e-6 -> {
          roundToDecimals(((rawPrice - dayHigh) / dayHigh) * 100.0, 2)
        }
        else -> 0.0
      }
    }

    var lowPct = firstNonZeroPercentage(
      item,
      "L%", "l%", "low_pct", "lowPct", "low %", "l_pct"
    )
    if (lowPct == null || lowPct == 0.0) {
      lowPct = when {
        fallback != null && fallback.lowPct != 0.0 -> roundToDecimals(fallback.lowPct, 2)
        rawPrice > 0.0 && dayLow > 0.0 && abs(rawPrice - dayLow) > 1e-6 -> {
          roundToDecimals(((rawPrice - dayLow) / dayLow) * 100.0, 2)
        }
        else -> 0.0
      }
    }

    // 4. Extract Volume
    val rawVolObj = firstMatchingValue(item, "volume", "vol", "Volume", "Vol", "total_volume")
    var volume = parseVolume(rawVolObj?.toString())
    if (volume <= 0L && fallback != null && fallback.volume > 0L) {
      volume = fallback.volume
    }

    // 5. Extract Relative Volume (Vr / RVol) & Average Volume
    val rawRVolObj = firstMatchingValue(item, "rvol", "rVol", "vr", "Vr", "vol_ratio")
    var rVol = parseCleanDouble(rawRVolObj?.toString()) ?: 0.0
    if (rVol > 15.0) {
      rVol = roundToDecimals(1.0 + (rVol / 100.0), 2)
    } else if (rVol <= 0.0) {
      rVol = fallback?.rVol ?: 1.0
    }
    val avgVolume = fallback?.avgVolume ?: 0L

    val extraMap = mutableMapOf<String, String>()
    if (safePerChg != 0.0) extraMap["D%"] = formatPercentage(safePerChg, decimals = 2)
    if (highPct != 0.0) extraMap["H%"] = formatPercentage(highPct, decimals = 2)
    if (lowPct != 0.0) extraMap["L%"] = formatPercentage(lowPct, decimals = 2)
    if (volume > 0L) extraMap["Volume"] = volume.toString()
    if (rVol > 0.0) extraMap["RVol"] = String.format(Locale.US, "%.2fx", rVol)

    val bseCode = firstNonBlankString(item, "bsecode", "bse_code")
    val srVal = (parseCleanDouble(firstMatchingValue(item, "sr", "sno", "id")) ?: 1.0).toInt().coerceAtLeast(1)

    return ParsedScreenerRow(
      sr = srVal,
      symbol = symbol,
      name = name,
      bseCode = bseCode,
      closePrice = roundToDecimals(rawPrice, 2),
      perChg = safePerChg,
      highPct = roundToDecimals(highPct, 2),
      lowPct = roundToDecimals(lowPct, 2),
      volume = volume,
      rVol = roundToDecimals(rVol, 2),
      avgVolume = avgVolume,
      extraIndicators = extraMap
    )
  }

  data class AtlasWidgetDefinition(
    val id: String,
    val title: String,
    val chartinkQuery: String,
    val timeframe: String,
    val category: String,
    val sentiment: String,
    val description: String = "",
    val rawWidgetId: String = "",
    val scanClauseFallback: String = ""
  )

  fun extractCsrfTokenFromHtml(html: String): String? {
    if (html.isBlank()) return null
    val metaRegex = Regex(
      """<meta\s+name=["']csrf-token["']\s+content=["']([^"']+)["']""",
      RegexOption.IGNORE_CASE
    )
    return metaRegex.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
  }

  private fun unescapeHtmlEntities(raw: String): String {
    return raw
      .replace("&quot;", "\"")
      .replace("&#34;", "\"")
      .replace("&#039;", "'")
      .replace("&#39;", "'")
      .replace("&apos;", "'")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&amp;", "&")
  }

  /**
   * Parses live Chartink Atlas Dashboard HTML (e.g. `https://chartink.com/dashboard/488230`)
   * extracting embedded Inertia `data-page` JSON or inline script widget configs (`scan_clause` / `query`).
   */
  fun parseAtlasDashboardWidgetsFromHtml(
    html: String,
    dashboardId: String = "488230"
  ): List<AtlasWidgetDefinition> {
    if (html.isBlank()) return emptyList()
    val discovered = mutableListOf<AtlasWidgetDefinition>()
    val seenQueries = mutableSetOf<String>()

    fun inferTimeframe(rawTitle: String, rawQuery: String, rawTf: String): String {
      if (rawTf.isNotBlank()) return rawTf.trim()
      val combo = "$rawTitle $rawQuery".lowercase(Locale.US)
      return when {
        combo.contains("3 minute") || combo.contains("3 min") -> "3 min"
        combo.contains("1 minute") || combo.contains("1 min") -> "1 min"
        combo.contains("5 minute") || combo.contains("5 min") -> "5 min"
        combo.contains("15 minute") || combo.contains("15 min") -> "15 min"
        combo.contains("30 minute") || combo.contains("30 min") -> "30 min"
        combo.contains("weekly") -> "Weekly"
        combo.contains("daily") -> "Daily"
        else -> "Realtime"
      }
    }

    fun inferSentiment(rawTitle: String, rawQuery: String): String {
      val low = "$rawTitle $rawQuery".lowercase(Locale.US)
      return if (low.contains("bearish") || low.contains("short") || low.contains("breakdown") ||
        low.contains("crossed below") || low.contains("sell")
      ) {
        "BEARISH"
      } else {
        "BULLISH"
      }
    }

    fun inferCategory(rawTitle: String, rawCat: String, sentiment: String): String {
      if (rawCat.isNotBlank()) return rawCat.trim()
      if (sentiment == "BEARISH") return "Bearish"
      val low = rawTitle.lowercase(Locale.US)
      return when {
        low.contains("breakout") || low.contains("high") -> "Breakout"
        low.contains("momentum") || low.contains("rsi") || low.contains("adx") -> "Momentum"
        low.contains("swing") || low.contains("bollinger") -> "Swing"
        else -> "Intraday"
      }
    }

    fun sanitizeNumericId(raw: String): String {
      val trimmed = raw.trim()
      if (trimmed.isBlank()) return ""
      // Moshi decodes JSON integers as Double (e.g., 9001 -> "9001.0")
      val asDouble = trimmed.toDoubleOrNull()
      if (asDouble != null && asDouble == asDouble.toLong().toDouble() && asDouble >= 0.0) {
        return asDouble.toLong().toString()
      }
      return trimmed
    }

    fun inspectJsonNode(node: Any?, depth: Int = 0) {
      if (node == null || depth > 8) return
      when (node) {
        is List<*> -> node.forEach { inspectJsonNode(it, depth + 1) }
        is Map<*, *> -> {
          val configMap = node["config"] as? Map<*, *>
          val rawScanClause = firstNonBlankString(node, "scan_clause", "scanClause")
            .ifBlank { configMap?.let { firstNonBlankString(it, "scan_clause", "scanClause") }.orEmpty() }
          val rawWidgetQuery = firstNonBlankString(node, "query", "chartinkQuery", "clause")
            .ifBlank { configMap?.let { firstNonBlankString(it, "query", "chartinkQuery", "clause") }.orEmpty() }

          val primaryQuery = rawScanClause.ifBlank { rawWidgetQuery }
          val fallbackClause = when {
            rawScanClause.isNotBlank() && !isAtlasWidgetQuery(rawScanClause) -> rawScanClause
            rawWidgetQuery.isNotBlank() -> extractScreenerClauseFromAtlasQuery(rawWidgetQuery).orEmpty()
            else -> extractScreenerClauseFromAtlasQuery(primaryQuery).orEmpty()
          }

          if (primaryQuery.isNotBlank() && primaryQuery.length >= 6) {
            val rawTitle = firstNonBlankString(node, "name", "title", "label")
              .ifBlank { configMap?.let { firstNonBlankString(it, "name", "title", "label") }.orEmpty() }
              .ifBlank { "Atlas Screener #${discovered.size + 1}" }
            val cleanRawId = sanitizeNumericId(firstNonBlankString(node, "id", "widget_id", "widgetId"))
            val rawIdInt = cleanRawId.toIntOrNull()
            // Avoid colliding live Atlas widget IDs with synthetic baseline scanner IDs ("488230-1".."488230-8")
            val widgetId = when {
              cleanRawId.isNotBlank() && (rawIdInt == null || rawIdInt > 8) -> "$dashboardId-$cleanRawId"
              cleanRawId.isNotBlank() -> "$dashboardId-w-$cleanRawId"
              else -> "$dashboardId-w-${discovered.size + 1}"
            }
            val rawTf = firstNonBlankString(node, "timeframe", "interval")
              .ifBlank { configMap?.let { firstNonBlankString(it, "timeframe", "interval") }.orEmpty() }
            val rawCat = firstNonBlankString(node, "category")
            val desc = firstNonBlankString(node, "description", "notes")
            val normKey = "${rawTitle.lowercase(Locale.US)}::${primaryQuery.replace(Regex("\\s+"), " ").trim().lowercase(Locale.US)}"
            if (seenQueries.add(normKey)) {
              val sentiment = inferSentiment(rawTitle, primaryQuery)
              discovered.add(
                AtlasWidgetDefinition(
                  id = widgetId,
                  title = rawTitle,
                  chartinkQuery = primaryQuery.trim(),
                  timeframe = inferTimeframe(rawTitle, primaryQuery, rawTf),
                  category = inferCategory(rawTitle, rawCat, sentiment),
                  sentiment = sentiment,
                  description = desc,
                  rawWidgetId = cleanRawId,
                  scanClauseFallback = fallbackClause.trim()
                )
              )
            }
          }

          node.values.forEach { inspectJsonNode(it, depth + 1) }
        }
      }
    }

    fun tryParseJsonFragment(rawJson: String) {
      val trimmed = rawJson.trim()
      if (trimmed.isBlank()) return
      try {
        when {
          trimmed.startsWith("{") -> inspectJsonNode(mapAdapter.fromJson(trimmed))
          trimmed.startsWith("[") -> inspectJsonNode(listAdapter.fromJson(trimmed))
        }
      } catch (_: Exception) {
      }
    }

    fun extractBalancedJsonFrom(source: String, openIdx: Int): String? {
      if (openIdx !in source.indices) return null
      val openChar = source[openIdx]
      val closeChar = when (openChar) {
        '{' -> '}'
        '[' -> ']'
        else -> return null
      }
      var depth = 0
      var inString = false
      var escaped = false
      for (i in openIdx until source.length) {
        val ch = source[i]
        if (inString) {
          if (escaped) {
            escaped = false
          } else if (ch == '\\') {
            escaped = true
          } else if (ch == '"') {
            inString = false
          }
          continue
        }
        when (ch) {
          '"' -> inString = true
          openChar -> depth++
          closeChar -> {
            depth--
            if (depth == 0) {
              return source.substring(openIdx, i + 1)
            }
          }
        }
      }
      return null
    }

    // 0. Direct JSON API payload (e.g. /dashboards/488230)
    val trimmedInput = html.trim()
    if (trimmedInput.startsWith("{") || trimmedInput.startsWith("[")) {
      tryParseJsonFragment(trimmedInput)
      if (discovered.isNotEmpty()) return discovered
    }

    // 1. Check Inertia data-page="..." and Vue prop attributes (:widgets, :dashboard, data-widgets, data-dashboard)
    val attrRegex = Regex(
      """(?:data-page|data-widgets|data-dashboard|:widgets|:dashboard|v-bind:widgets|v-bind:dashboard)\s*=\s*(["'])(.*?)\1""",
      setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    attrRegex.findAll(html).forEach { match ->
      val encodedJson = match.groupValues.getOrNull(2).orEmpty()
      val decodedJson = unescapeHtmlEntities(encodedJson).trim()
      tryParseJsonFragment(decodedJson)
    }

    // 2. Fallback: scan inline <script> blocks for JSON objects/arrays containing scan_clause or widgets
    if (discovered.isEmpty()) {
      val scriptRegex = Regex("""<script[^>]*>(.*?)</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
      val anchorRegex = Regex("""(?:widgets|dashboard|__INITIAL_STATE__|page)\s*[:=]\s*([\[{])""", RegexOption.IGNORE_CASE)
      scriptRegex.findAll(html).forEach { m ->
        val body = m.groupValues.getOrNull(1).orEmpty()
        if (body.contains("scan_clause", ignoreCase = true) || body.contains("widgets", ignoreCase = true)) {
          anchorRegex.findAll(body).forEach { anchor ->
            val openIdx = anchor.range.last
            extractBalancedJsonFrom(body, openIdx)?.let(::tryParseJsonFragment)
          }
          if (discovered.isEmpty()) {
            val startIdx = body.indexOf('{')
            val endIdx = body.lastIndexOf('}')
            if (startIdx in 0 until endIdx) {
              tryParseJsonFragment(body.substring(startIdx, endIdx + 1))
            }
          }
        }
      }
    }

    return discovered
  }

  /**
   * Parses extra columns JSON from WebView row click without relying on Android `org.json`.
   */
  fun parseExtraColumnsJson(extraColsJson: String?): Map<String, String> {
    if (extraColsJson.isNullOrBlank()) return emptyMap()
    val trimmed = extraColsJson.trim()
    if (!trimmed.startsWith("{")) return emptyMap()
    return try {
      val parsed = mapAdapter.fromJson(trimmed) ?: return emptyMap()
      val result = mutableMapOf<String, String>()
      for ((k, v) in parsed) {
        val keyStr = k?.toString()?.trim().orEmpty()
        val valStr = v?.toString()?.trim().orEmpty()
        if (keyStr.isNotBlank() && valStr.isNotBlank() && !keyStr.startsWith("Col_")) {
          result[keyStr] = valStr
        }
      }
      result
    } catch (_: Exception) {
      emptyMap()
    }
  }

  /**
   * Parses a JSON array of stock symbols (e.g. `["RELIANCE", "BSE"]`) into normalized ticker strings.
   */
  fun parseSymbolJsonArray(symbolsJson: String?): List<String> {
    if (symbolsJson.isNullOrBlank()) return emptyList()
    val trimmed = symbolsJson.trim()
    if (!trimmed.startsWith("[")) return emptyList()
    return try {
      val list = listAdapter.fromJson(trimmed) ?: return emptyList()
      list.mapNotNull { it?.toString()?.let(::normalizeSymbol)?.takeIf { s -> s.isNotBlank() } }.distinct()
    } catch (_: Exception) {
      emptyList()
    }
  }

  fun stripHtmlTags(raw: String): String {
    if (!raw.contains('<') && !raw.contains('&')) return raw.trim()
    return raw
      .replace(htmlTagRegex, " ")
      .replace("&amp;", "&", ignoreCase = true)
      .replace("&nbsp;", " ", ignoreCase = true)
      .replace("&lt;", "<", ignoreCase = true)
      .replace("&gt;", ">", ignoreCase = true)
      .replace("&#39;", "'")
      .replace("&quot;", "\"")
      .replace(Regex("\\s+"), " ")
      .trim()
  }

  /**
   * Extracts a clean numerical Double from price, percentage, or indicator strings.
   */
  fun parseCleanDouble(raw: Any?): Double? {
    if (raw == null) return null
    if (raw is Number) {
      val d = raw.toDouble()
      return if (d.isNaN() || d.isInfinite()) null else d
    }
    val str = stripHtmlTags(raw.toString())
    if (str.isEmpty() ||
      str.equals("null", ignoreCase = true) ||
      str.equals("na", ignoreCase = true) ||
      str.equals("n/a", ignoreCase = true) ||
      str == "-" ||
      str == "—" ||
      str == "--"
    ) {
      return null
    }

    val cleaned = str
      .replace("₹", "")
      .replace("Rs.", "", ignoreCase = true)
      .replace("Rs", "", ignoreCase = true)
      .replace("INR", "", ignoreCase = true)
      .replace("%", "")
      .replace(",", "")
      .replace("+", "")
      .replace("x", "", ignoreCase = true)
      .trim()

    cleaned.toDoubleOrNull()?.let { d ->
      if (!d.isNaN() && !d.isInfinite()) return d
    }

    val match = numericRegex.find(cleaned)?.value ?: return null
    return match.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
  }

  fun parsePrice(raw: Any?): Double {
    val value = parseCleanDouble(raw) ?: return 0.0
    return if (value > 0.0) roundToDecimals(value, 2) else 0.0
  }

  fun parsePercentage(raw: Any?): Double {
    val value = parseCleanDouble(raw) ?: return 0.0
    return roundToDecimals(value, 2)
  }

  /**
   * Parses volume strings including Indian (`Cr`, `L` / `Lakh`) and international (`M`, `K`, `B`) suffixes.
   */
  fun parseVolume(raw: String?): Long {
    if (raw.isNullOrBlank()) return 0L
    val s = stripHtmlTags(raw)
      .uppercase(Locale.US)
      .replace(",", "")
      .replace("SHARES", "")
      .trim()
    if (s.isEmpty() || s == "-" || s == "—" || s == "N/A") return 0L

    return try {
      when {
        s.endsWith("CR") || s.endsWith("CRORE") -> {
          val num = parseCleanDouble(s.removeSuffix("CRORE").removeSuffix("CR")) ?: 0.0
          (num * 10_000_000.0).toLong().coerceAtLeast(0L)
        }
        s.endsWith("LAC") || s.endsWith("LAKH") || s.endsWith("L") -> {
          val num = parseCleanDouble(s.removeSuffix("LAKH").removeSuffix("LAC").removeSuffix("L")) ?: 0.0
          (num * 100_000.0).toLong().coerceAtLeast(0L)
        }
        s.endsWith("B") -> {
          val num = parseCleanDouble(s.removeSuffix("B")) ?: 0.0
          (num * 1_000_000_000.0).toLong().coerceAtLeast(0L)
        }
        s.endsWith("M") || s.endsWith("MN") -> {
          val num = parseCleanDouble(s.removeSuffix("MN").removeSuffix("M")) ?: 0.0
          (num * 1_000_000.0).toLong().coerceAtLeast(0L)
        }
        s.endsWith("K") -> {
          val num = parseCleanDouble(s.removeSuffix("K")) ?: 0.0
          (num * 1_000.0).toLong().coerceAtLeast(0L)
        }
        else -> {
          (parseCleanDouble(s) ?: 0.0).toLong().coerceAtLeast(0L)
        }
      }
    } catch (_: Exception) {
      0L
    }
  }

  /**
   * Formats a percentage with a leading `+` for positive numbers and rounds to [decimals] places.
   */
  fun formatPercentage(
    value: Double?,
    decimals: Int = 1,
    includePlusOnPositive: Boolean = true
  ): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "N/A"
    val rounded = roundToDecimals(value, decimals)
    val normalized = if (abs(rounded) < 1e-9) 0.0 else rounded
    val pattern = "%.${decimals.coerceIn(1, 2)}f%%"
    val formatted = String.format(Locale.US, pattern, normalized)
    return if (includePlusOnPositive && normalized > 0.0) "+$formatted" else formatted
  }

  /**
   * Formats volume in compact Indian market notation (`Cr`, `L`, `K`).
   */
  fun formatVolume(volume: Long): String {
    if (volume <= 0L) return "—"
    return when {
      volume >= 10_000_000L -> String.format(Locale.US, "%.2f Cr", volume / 10_000_000.0)
      volume >= 100_000L -> String.format(Locale.US, "%.2f L", volume / 100_000.0)
      volume >= 1_000L -> String.format(Locale.US, "%.1f K", volume / 1_000.0)
      else -> volume.toString()
    }
  }

  /**
   * Formats price in INR (`₹1,234.50`).
   */
  fun formatPrice(price: Double?): String {
    if (price == null || price.isNaN() || price.isInfinite() || price <= 0.0) return "—"
    return "₹${String.format(Locale.US, "%,.2f", roundToDecimals(price, 2))}"
  }

  /**
   * Resolves the conditional UI color hex (`#10B981` green for positive, `#EF4444` red for negative,
   * `#94A3B8` slate for zero/unavailable).
   */
  fun resolvePercentageColorHex(value: Double?): String {
    if (value == null || value.isNaN() || value.isInfinite()) return NEUTRAL_HEX
    val rounded = roundToDecimals(value, 2)
    return when {
      rounded > 0.0 -> POSITIVE_HEX
      rounded < 0.0 -> NEGATIVE_HEX
      else -> NEUTRAL_HEX
    }
  }

  fun normalizeSymbol(symbol: String): String {
    val hrefSym = stockHrefRegex.find(symbol)?.groupValues?.getOrNull(1)
    val base = hrefSym ?: stripHtmlTags(symbol)
    return base.trim()
      .uppercase(Locale.US)
      .removePrefix("NSE:")
      .removePrefix("BSE:")
      .removeSuffix(".NS")
      .removeSuffix(".BO")
      .removeSuffix("-EQ")
      .trim()
  }

  fun isValidStockSymbol(symbol: String): Boolean {
    if (symbol.length !in 2..16) return false
    if (symbol.all { it.isDigit() }) return false
    return symbol.all { it.isLetterOrDigit() || it == '&' || it == '-' || it == '_' }
  }

  fun roundToDecimals(value: Double, decimals: Int = 2): Double {
    val factor = 10.0.pow(decimals.toDouble())
    return round(value * factor) / factor
  }

  private fun firstMatchingValue(map: Map<*, *>, vararg keys: String): Any? {
    for (target in keys) {
      if (map.containsKey(target)) {
        val v = map[target]
        if (v != null && v.toString().isNotBlank()) return v
      }
    }
    for ((k, v) in map) {
      val kStr = k?.toString()?.trim() ?: continue
      if (keys.any { it.equals(kStr, ignoreCase = true) }) {
        if (v != null && v.toString().isNotBlank()) return v
      }
    }
    return null
  }

  private fun firstNonBlankString(map: Map<*, *>, vararg keys: String): String {
    val raw = stripHtmlTags(firstMatchingValue(map, *keys)?.toString().orEmpty())
    return if (raw.equals("null", ignoreCase = true)) "" else raw
  }

  private fun firstValidPositiveDouble(map: Map<*, *>, vararg keys: String): Double? {
    for (key in keys) {
      val raw = firstMatchingValue(map, key) ?: continue
      val parsed = parseCleanDouble(raw)
      if (parsed != null && parsed > 0.0) return parsed
    }
    return null
  }

  private fun firstNonZeroPercentage(map: Map<*, *>, vararg keys: String): Double? {
    var sawZero = false
    for (key in keys) {
      val raw = firstMatchingValue(map, key) ?: continue
      val parsed = parseCleanDouble(raw) ?: continue
      if (abs(parsed) > 1e-6) {
        return parsed
      } else {
        sawZero = true
      }
    }
    return if (sawZero) 0.0 else null
  }
}
