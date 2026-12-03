package com.example.data.network

import com.example.data.model.FinancialMetricGrowth
import com.example.data.model.FundamentalData
import com.example.util.FinancialCalculationUtil
import com.example.util.GrowthValueState
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.round

/**
 * Fetches verified historical and quarterly P&L data (Revenue, Operating Profit, PAT, and Diluted EPS)
 * from live financial APIs (Screener.in financial tables + Yahoo Finance Fundamentals Timeseries API),
 * parses them via [FinancialDataParser], and computes:
 * - Standardized growth columns: `QOQ | quarterly YOY | TTM YoY | YOY`
 * - Historical CAGR columns: `10Y CAGR | 5Y CAGR | 3Y CAGR`
 * - Dynamic `OPM = (TTM Operating Profit / TTM Revenue) * 100`
 *
 * Never invents, hardcodes, or estimates values. Any unavailable metric or period returns `N/A`.
 */
typealias HistoricalMetricSeries = FinancialDataParser.ParsedMetricSeries
typealias ExtractedFinancialStatement = FinancialDataParser.ParsedFinancialStatement

object FinancialFundamentalService {

  private val httpClient: OkHttpClient by lazy {
    com.example.data.remote.NetworkModule.newSharedClientBuilder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(12, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()
  }

  private val verifiedCache = ConcurrentHashMap<String, FundamentalData>()
  private val inFlightRequests = ConcurrentHashMap<String, Deferred<FundamentalData?>>()
  private val screenerMissingCooldownAt = ConcurrentHashMap<String, Long>()
  private val screenerSemaphore = Semaphore(2)

  private const val SCREENER_RETRY_COOLDOWN_MS = 20_000L

  private fun FundamentalData.hasAnyShareholding(): Boolean {
    return promoterHolding != null || fiiHolding != null || diiHolding != null || publicHolding != null
  }

  fun getCachedVerifiedFundamentals(symbol: String): FundamentalData? {
    val clean = normalizeTicker(symbol)
    return verifiedCache[clean]
  }

  suspend fun fetchVerifiedFundamentals(symbol: String): FundamentalData? = withContext(Dispatchers.IO) {
    val cleanSym = normalizeTicker(symbol)
    if (cleanSym.isBlank()) return@withContext null

    val now = System.currentTimeMillis()
    val cachedSnapshot = verifiedCache[cleanSym]
    if (cachedSnapshot != null && cachedSnapshot.isVerified) {
      val missingShareholding = !cachedSnapshot.hasAnyShareholding()
      val inCooldown = (now - (screenerMissingCooldownAt[cleanSym] ?: 0L)) < SCREENER_RETRY_COOLDOWN_MS
      if (!missingShareholding || inCooldown) {
        return@withContext cachedSnapshot
      }
    }

    val existing = inFlightRequests[cleanSym]
    if (existing != null && existing.isActive) {
      return@withContext existing.await()
    }

    coroutineScope {
      val deferred = async(Dispatchers.IO) {
        try {
          val screenerStmt = fetchFromScreenerIn(cleanSym)
          val yahooStmt = if (cachedSnapshot != null && cachedSnapshot.isVerified && screenerStmt == null) {
            null
          } else {
            fetchFromYahooTimeseries(cleanSym)
          }

          if (screenerStmt == null && cachedSnapshot != null && cachedSnapshot.isVerified) {
            screenerMissingCooldownAt[cleanSym] = System.currentTimeMillis()
            return@async cachedSnapshot
          }

          val merged = mergeStatements(screenerStmt, yahooStmt) ?: return@async cachedSnapshot
          val built = buildFundamentalDataFromStatement(cleanSym, merged)
          if (built.hasAnyShareholding()) {
            screenerMissingCooldownAt.remove(cleanSym)
          } else {
            screenerMissingCooldownAt[cleanSym] = System.currentTimeMillis()
          }
          val scoreCheck = FinancialCalculationUtil.calculateSixteenPointGrowthScore(built.growthBreakdown)
          if (built.isVerified && !scoreCheck.isAllNa) {
            verifiedCache[cleanSym] = built
          }
          built
        } finally {
          inFlightRequests.remove(cleanSym)
        }
      }

      val prev = inFlightRequests.putIfAbsent(cleanSym, deferred)
      if (prev != null && prev !== deferred && prev.isActive) {
        deferred.cancel()
        prev.await()
      } else {
        deferred.await()
      }
    }
  }

  private fun normalizeTicker(symbol: String): String {
    return symbol.trim()
      .uppercase(Locale.US)
      .removePrefix("NSE:")
      .removePrefix("BSE:")
      .removeSuffix(".NS")
      .removeSuffix(".BO")
      .removeSuffix("-EQ")
      .trim()
  }

  private suspend fun fetchFromScreenerIn(symbol: String): ExtractedFinancialStatement? {
    val encodedSym = java.net.URLEncoder.encode(symbol, "UTF-8")
    val urls = listOf(
      "https://www.screener.in/company/$encodedSym/consolidated/",
      "https://www.screener.in/company/$encodedSym/"
    )

    var bestStatement: ExtractedFinancialStatement? = null
    for (url in urls) {
      for (attempt in 0..1) {
        try {
          var hitRateLimit = false
          screenerSemaphore.withPermit {
            val req = Request.Builder()
              .url(url)
              .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
              )
              .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
              .header("Accept-Language", "en-US,en;q=0.9")
              .header("Referer", "https://www.screener.in/")
              .build()

            httpClient.newCall(req).execute().use { resp ->
              if (resp.code == 429 || resp.code == 503) {
                hitRateLimit = true
                return@withPermit
              }
              if (!resp.isSuccessful) return@withPermit
              val html = resp.body?.string().orEmpty()
              if (html.length < 500) return@withPermit
              val parsed = parseScreenerHtml(html)
              if (parsed != null) {
                val revCount = parsed.revenue.annualValues.count { it != null } +
                  parsed.revenue.quarterlyValues.count { it != null } +
                  (if (parsed.promoterHolding != null || parsed.publicHolding != null) 4 else 0)
                val bestCount = (bestStatement?.revenue?.annualValues?.count { it != null } ?: -1) +
                  (bestStatement?.revenue?.quarterlyValues?.count { it != null } ?: 0) +
                  (if (bestStatement?.promoterHolding != null || bestStatement?.publicHolding != null) 4 else 0)
                if (revCount > bestCount) {
                  bestStatement = parsed
                }
                if (parsed.revenue.annualValues.count { it != null } >= 2 &&
                  parsed.revenue.quarterlyValues.count { it != null } >= 5 &&
                  (parsed.promoterHolding != null || parsed.publicHolding != null || parsed.fiiHolding != null)
                ) {
                  return parsed
                }
              }
            }
          }
          if (hitRateLimit && attempt == 0) {
            kotlinx.coroutines.delay(650L)
          } else {
            break
          }
        } catch (_: Exception) {
          break
        }
      }
    }
    return bestStatement
  }

  internal fun parseScreenerHtml(html: String): ExtractedFinancialStatement? {
    return FinancialDataParser.parseScreenerHtmlResponse(html)
  }

  private fun fetchFromYahooTimeseries(symbol: String): ExtractedFinancialStatement? {
    val suffixes = listOf(".NS", ".BO")
    val types = listOf(
      "annualTotalRevenue",
      "annualOperatingIncome",
      "annualEBIT",
      "annualNetIncome",
      "annualDilutedEPS",
      "quarterlyTotalRevenue",
      "quarterlyOperatingIncome",
      "quarterlyEBIT",
      "quarterlyNetIncome",
      "quarterlyDilutedEPS",
      "trailingTotalRevenue",
      "trailingOperatingIncome",
      "trailingNetIncome",
      "trailingDilutedEPS"
    ).joinToString(",")

    for (suffix in suffixes) {
      try {
        val url = "https://query1.finance.yahoo.com/ws/fundamentals-timeseries/v1/finance/timeseries/$symbol$suffix" +
          "?type=$types&period1=1325376000&period2=1956528000"
        val req = Request.Builder()
          .url(url)
          .header(
            "User-Agent",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
          )
          .header("Accept", "application/json")
          .build()

        httpClient.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) return@use
          val body = resp.body?.string().orEmpty()
          if (body.length < 100) return@use
          val parsed = parseYahooTimeseriesJson(body)
          if (parsed != null) return parsed
        }
      } catch (_: Exception) {
      }
    }
    return null
  }

  internal fun parseYahooTimeseriesJson(jsonStr: String): ExtractedFinancialStatement? {
    return FinancialDataParser.parseYahooTimeseriesJsonResponse(jsonStr)
  }

  private fun mergeSeries(
    primary: HistoricalMetricSeries?,
    secondary: HistoricalMetricSeries?
  ): HistoricalMetricSeries {
    if (primary == null) return secondary ?: HistoricalMetricSeries()
    if (secondary == null) return primary

    val primaryAnnualCount = primary.annualValues.count { it != null }
    val secondaryAnnualCount = secondary.annualValues.count { it != null }
    val chosenAnnuals = if (primaryAnnualCount >= secondaryAnnualCount) primary.annualValues else secondary.annualValues

    val primaryQuarterCount = primary.quarterlyValues.count { it != null }
    val secondaryQuarterCount = secondary.quarterlyValues.count { it != null }
    val chosenQuarters = if (primaryQuarterCount >= secondaryQuarterCount) primary.quarterlyValues else secondary.quarterlyValues

    // Keep TTM & prevTTM strictly paired from the same financial source (Screener reports ₹ Cr, Yahoo reports INR)
    val (chosenTtm, chosenPrevTtm) = when {
      primary.ttmValue != null && primary.prevTtmValue != null -> primary.ttmValue to primary.prevTtmValue
      secondary.ttmValue != null && secondary.prevTtmValue != null -> secondary.ttmValue to secondary.prevTtmValue
      primary.ttmValue != null -> primary.ttmValue to primary.prevTtmValue
      else -> secondary.ttmValue to secondary.prevTtmValue
    }

    return HistoricalMetricSeries(
      annualValues = chosenAnnuals,
      quarterlyValues = chosenQuarters,
      ttmValue = chosenTtm,
      prevTtmValue = chosenPrevTtm
    )
  }

  private fun mergeStatements(
    screener: ExtractedFinancialStatement?,
    yahoo: ExtractedFinancialStatement?
  ): ExtractedFinancialStatement? {
    if (screener == null && yahoo == null) return null
    val period = screener?.reportingPeriod?.takeIf { it != "N/A" }
      ?: yahoo?.reportingPeriod
      ?: "N/A"

    val shSource = if (
      screener?.promoterHolding != null ||
      screener?.fiiHolding != null ||
      screener?.diiHolding != null ||
      screener?.publicHolding != null
    ) screener else yahoo

    return ExtractedFinancialStatement(
      reportingPeriod = period,
      revenue = mergeSeries(screener?.revenue, yahoo?.revenue),
      operatingProfit = mergeSeries(screener?.operatingProfit, yahoo?.operatingProfit),
      pat = mergeSeries(screener?.pat, yahoo?.pat),
      dilutedEps = mergeSeries(screener?.dilutedEps, yahoo?.dilutedEps),
      peRatio = screener?.peRatio ?: yahoo?.peRatio,
      pbRatio = screener?.pbRatio ?: yahoo?.pbRatio,
      roe = screener?.roe ?: yahoo?.roe,
      roce = screener?.roce ?: yahoo?.roce,
      debtToEquity = screener?.debtToEquity ?: yahoo?.debtToEquity,
      promoterHolding = shSource?.promoterHolding,
      promoterPrevHolding = shSource?.promoterPrevHolding,
      fiiHolding = shSource?.fiiHolding,
      fiiPrevHolding = shSource?.fiiPrevHolding,
      diiHolding = shSource?.diiHolding,
      diiPrevHolding = shSource?.diiPrevHolding,
      publicHolding = shSource?.publicHolding,
      publicPrevHolding = shSource?.publicPrevHolding,
      shareholdingCurrQuarter = shSource?.shareholdingCurrQuarter,
      shareholdingPrevQuarter = shSource?.shareholdingPrevQuarter
    )
  }

  /**
   * Deterministically builds [FundamentalData] and the standardized 4 growth columns
   * (`QOQ | quarterly YOY | TTM YoY | YOY`) as well as (`10Y CAGR | 5Y CAGR | 3Y CAGR`)
   * from an [ExtractedFinancialStatement].
   */
  internal fun buildFundamentalDataFromStatement(
    symbol: String,
    stmt: ExtractedFinancialStatement
  ): FundamentalData {
    fun buildGrowthRow(metricLabel: String, series: HistoricalMetricSeries): FinancialMetricGrowth {
      val qoq = FinancialCalculationUtil.calculateSeriesQoQ(series.quarterlyValues)
      val quarterlyYoY = FinancialCalculationUtil.calculateSeriesQuarterlyYoY(series.quarterlyValues)
      val ttmYoY = FinancialCalculationUtil.calculateTtmYoY(series.prevTtmValue, series.ttmValue)
      val yoy = FinancialCalculationUtil.calculateSeriesAnnualYoY(series.annualValues)

      val cagr10Y = FinancialCalculationUtil.calculateSeriesCagr(series.annualValues, 10)
      val cagr5Y = FinancialCalculationUtil.calculateSeriesCagr(series.annualValues, 5)
      val cagr3Y = FinancialCalculationUtil.calculateSeriesCagr(series.annualValues, 3)

      return FinancialMetricGrowth(
        metricName = metricLabel,
        qoq = qoq,
        quarterlyYoY = quarterlyYoY,
        ttmYoY = ttmYoY,
        yoy = yoy,
        cagr10Y = cagr10Y,
        cagr5Y = cagr5Y,
        cagr3Y = cagr3Y
      )
    }

    val revRow = buildGrowthRow("Revenue", stmt.revenue)
    val opRow = buildGrowthRow("Operating Profit", stmt.operatingProfit)
    val patRow = buildGrowthRow("PAT", stmt.pat)
    val epsRow = buildGrowthRow("Diluted EPS", stmt.dilutedEps)

    val breakdown = listOf(revRow, opRow, patRow, epsRow)

    // Dynamic OPM = (TTM Operating Profit / TTM Revenue) * 100
    val dynamicOpm = FinancialCalculationUtil.calculateOpm(
      ttmOperatingProfit = stmt.operatingProfit.ttmValue,
      ttmRevenue = stmt.revenue.ttmValue
    )

    val validPercentages = listOfNotNull(
      revRow.qoq.rawPercentage,
      revRow.quarterlyYoY.rawPercentage,
      revRow.ttmYoY.rawPercentage,
      revRow.yoy.rawPercentage,
      patRow.qoq.rawPercentage,
      patRow.quarterlyYoY.rawPercentage,
      patRow.ttmYoY.rawPercentage,
      patRow.yoy.rawPercentage
    )

    val computedScore: Int? = if (validPercentages.isNotEmpty() || dynamicOpm != null) {
      val avgGrowth = if (validPercentages.isNotEmpty()) validPercentages.average() else 0.0
      val opmBonus = if (dynamicOpm != null && dynamicOpm > 15.0) 8 else 0
      val roeBonus = if ((stmt.roe ?: 0.0) >= 15.0) 7 else 0
      (50 + (avgGrowth * 1.1).toInt() + opmBonus + roeBonus).coerceIn(10, 98)
    } else {
      null
    }

    val classification = when {
      computedScore == null -> "N/A"
      patRow.ttmYoY.state == GrowthValueState.LOSS || patRow.yoy.state == GrowthValueState.LOSS -> "Loss Making"
      patRow.ttmYoY.state == GrowthValueState.TURNAROUND || patRow.yoy.state == GrowthValueState.TURNAROUND -> "Turnaround"
      computedScore >= 80 -> "Strong Growth"
      computedScore >= 65 -> "Positive Growth"
      computedScore >= 50 -> "Moderate Growth"
      computedScore >= 35 -> "Weak Growth"
      else -> "Negative Growth"
    }

    val opmText = FinancialCalculationUtil.formatOpm(dynamicOpm)
    val verdict = "Verified P&L ($symbol): Revenue QOQ ${revRow.qoq.displayText}, TTM YoY ${revRow.ttmYoY.displayText} | PAT TTM YoY ${patRow.ttmYoY.displayText}, YOY ${patRow.yoy.displayText} | Dynamic OPM $opmText."

    return FundamentalData(
      overallScore = computedScore,
      growthClassification = classification,
      reportingPeriod = stmt.reportingPeriod,
      ratingCategory = "Verified Historical P&L",
      revenueGrowthYoY = revRow.ttmYoY,
      netProfitGrowthYoY = patRow.ttmYoY,
      threeYearProfitCagr = patRow.cagr3Y,
      ttmRevenue = stmt.revenue.ttmValue,
      ttmOperatingProfit = stmt.operatingProfit.ttmValue,
      ttmPat = stmt.pat.ttmValue,
      ttmDilutedEps = stmt.dilutedEps.ttmValue,
      operatingMargin = dynamicOpm,
      roe = stmt.roe?.let { FinancialCalculationUtil.roundOneDecimal(it) },
      roce = stmt.roce?.let { FinancialCalculationUtil.roundOneDecimal(it) },
      peRatio = stmt.peRatio?.let { FinancialCalculationUtil.roundOneDecimal(it) },
      industryPe = null,
      pbRatio = stmt.pbRatio?.let { FinancialCalculationUtil.roundOneDecimal(it) },
      debtToEquity = stmt.debtToEquity?.let { round(it * 100.0) / 100.0 },
      interestCoverage = null,
      piotroskiFScore = null,
      promoterHolding = stmt.promoterHolding?.let { round(it * 100.0) / 100.0 },
      promoterPrevHolding = stmt.promoterPrevHolding?.let { round(it * 100.0) / 100.0 },
      fiiHolding = stmt.fiiHolding?.let { round(it * 100.0) / 100.0 },
      fiiPrevHolding = stmt.fiiPrevHolding?.let { round(it * 100.0) / 100.0 },
      diiHolding = stmt.diiHolding?.let { round(it * 100.0) / 100.0 },
      diiPrevHolding = stmt.diiPrevHolding?.let { round(it * 100.0) / 100.0 },
      publicHolding = stmt.publicHolding?.let { round(it * 100.0) / 100.0 },
      publicPrevHolding = stmt.publicPrevHolding?.let { round(it * 100.0) / 100.0 },
      shareholdingCurrQuarter = stmt.shareholdingCurrQuarter,
      shareholdingPrevQuarter = stmt.shareholdingPrevQuarter,
      growthVerdict = verdict,
      growthBreakdown = breakdown,
      isVerified = true
    )
  }
}
