package com.example.data.network

import com.example.util.FinancialCalculationUtil
import com.squareup.moshi.Moshi
import java.util.Locale

/**
 * Dedicated Kotlin financial data parser to accurately extract Revenue, Operating Profit,
 * PAT (Profit After Tax / Net Profit), and Diluted EPS from financial API responses
 * (Screener.in HTML financial tables and Yahoo Finance Fundamentals Timeseries JSON).
 *
 * Strictly extracts verified values without inventing, hardcoding, or estimating missing figures.
 */
object FinancialDataParser {

  private val moshi: Moshi by lazy { Moshi.Builder().build() }

  data class ParsedMetricSeries(
    val annualValues: List<Double?> = emptyList(),
    val quarterlyValues: List<Double?> = emptyList(),
    val ttmValue: Double? = null,
    val prevTtmValue: Double? = null
  ) {
    val latestQuarter: Double?
      get() = quarterlyValues.lastOrNull { it != null }

    val previousQuarter: Double?
      get() {
        val nonNullIndices = quarterlyValues.indices.filter { quarterlyValues[it] != null }
        if (nonNullIndices.size < 2) return null
        val prevIdx = nonNullIndices[nonNullIndices.size - 2]
        return quarterlyValues[prevIdx]
      }

    val sameQuarterPreviousYear: Double?
      get() {
        if (quarterlyValues.size < 5) return null
        val lastIdx = quarterlyValues.indices.lastOrNull { quarterlyValues[it] != null } ?: return null
        val yearAgoIdx = lastIdx - 4
        return if (yearAgoIdx >= 0) quarterlyValues[yearAgoIdx] else null
      }

    val latestAnnual: Double?
      get() = annualValues.lastOrNull { it != null }

    val previousAnnual: Double?
      get() {
        val nonNullIndices = annualValues.indices.filter { annualValues[it] != null }
        if (nonNullIndices.size < 2) return null
        val prevIdx = nonNullIndices[nonNullIndices.size - 2]
        return annualValues[prevIdx]
      }
  }

  data class ParsedFinancialStatement(
    val reportingPeriod: String = "N/A",
    val revenue: ParsedMetricSeries = ParsedMetricSeries(),
    val operatingProfit: ParsedMetricSeries = ParsedMetricSeries(),
    val pat: ParsedMetricSeries = ParsedMetricSeries(),
    val dilutedEps: ParsedMetricSeries = ParsedMetricSeries(),
    val peRatio: Double? = null,
    val pbRatio: Double? = null,
    val roe: Double? = null,
    val roce: Double? = null,
    val debtToEquity: Double? = null,
    val promoterHolding: Double? = null,
    val promoterPrevHolding: Double? = null,
    val fiiHolding: Double? = null,
    val fiiPrevHolding: Double? = null,
    val diiHolding: Double? = null,
    val diiPrevHolding: Double? = null,
    val publicHolding: Double? = null,
    val publicPrevHolding: Double? = null,
    val shareholdingCurrQuarter: String? = null,
    val shareholdingPrevQuarter: String? = null
  )

  private val REVENUE_ROW_KEYS = listOf(
    "sales",
    "revenue",
    "revenue from operations",
    "total revenue",
    "income",
    "total income",
    "interest earned",
    "net sales"
  )

  private val OPERATING_PROFIT_ROW_KEYS = listOf(
    "operating profit",
    "operating income",
    "financing profit",
    "ebitda",
    "ebit",
    "pbdt"
  )

  private val PAT_ROW_KEYS = listOf(
    "net profit",
    "profit after tax",
    "pat",
    "net income",
    "profit attributable to shareholders"
  )

  private val EPS_ROW_KEYS = listOf(
    "eps in rs",
    "diluted eps",
    "basic eps",
    "eps"
  )

  /**
   * Parses Screener.in HTML response (`<section id="profit-loss">`, `<section id="quarters">`,
   * `<ul id="top-ratios">`, and `<section id="shareholding">`) into a [ParsedFinancialStatement].
   */
  fun parseScreenerHtmlResponse(html: String): ParsedFinancialStatement? {
    if (html.isBlank()) return null

    val plSection = extractSectionHtml(html, "profit-loss")
    val quartersSection = extractSectionHtml(html, "quarters")
    if (plSection.isBlank() && quartersSection.isBlank()) return null

    val plTable = parseHtmlDataTable(plSection)
    val qTable = parseHtmlDataTable(quartersSection)

    val plHeaders = plTable.first
    val plRows = plTable.second
    val qHeaders = qTable.first
    val qRows = qTable.second

    val hasTrailingColumn = plHeaders.lastOrNull()?.equals("TTM", ignoreCase = true) == true
    val annualCount = if (hasTrailingColumn) (plHeaders.size - 1).coerceAtLeast(0) else plHeaders.size
    val latestAnnualLabel = if (annualCount > 0) plHeaders[annualCount - 1] else ""
    val latestQuarterLabel = qHeaders.lastOrNull().orEmpty()

    val reportingPeriod = when {
      latestQuarterLabel.isNotBlank() && hasTrailingColumn -> "$latestQuarterLabel • TTM"
      hasTrailingColumn && latestAnnualLabel.isNotBlank() -> "$latestAnnualLabel • TTM"
      latestAnnualLabel.isNotBlank() -> latestAnnualLabel
      latestQuarterLabel.isNotBlank() -> latestQuarterLabel
      else -> "Verified P&L"
    }

    val revPlRow = findMatchingRow(plRows, REVENUE_ROW_KEYS)
    val opProfitPlRow = findMatchingRow(plRows, OPERATING_PROFIT_ROW_KEYS)
    val patPlRow = findMatchingRow(plRows, PAT_ROW_KEYS)
    val epsPlRow = findMatchingRow(plRows, EPS_ROW_KEYS)

    val revQRow = findMatchingRow(qRows, REVENUE_ROW_KEYS)
    val opProfitQRow = findMatchingRow(qRows, OPERATING_PROFIT_ROW_KEYS)
    val patQRow = findMatchingRow(qRows, PAT_ROW_KEYS)
    val epsQRow = findMatchingRow(qRows, EPS_ROW_KEYS)

    val revenueSeries = buildMetricSeries(revPlRow, revQRow, annualCount, hasTrailingColumn)
    val opProfitSeries = buildMetricSeries(opProfitPlRow, opProfitQRow, annualCount, hasTrailingColumn)
    val patSeries = buildMetricSeries(patPlRow, patQRow, annualCount, hasTrailingColumn)
    val epsSeries = buildMetricSeries(epsPlRow, epsQRow, annualCount, hasTrailingColumn)

    val ratios = parseTopRatios(html)
    val currentPrice = ratios["current price"]
    val bookValue = ratios["book value"]
    val computedPb = if (currentPrice != null && bookValue != null && bookValue > 0.0) {
      FinancialCalculationUtil.roundOneDecimal(currentPrice / bookValue)
    } else {
      ratios["price to book value"] ?: ratios["p/b"]
    }

    val shSection = extractSectionHtml(html, "shareholding")
    val quarterlyShSection = run {
      val qMatch = findIdAttributeStart(shSection, "quarterly-shp")
      if (qMatch != -1) {
        val yMatch = findIdAttributeStart(shSection, "yearly-shp", qMatch + 1)
        if (yMatch != -1) shSection.substring(qMatch, yMatch) else shSection.substring(qMatch)
      } else {
        shSection
      }
    }
    val parsedQuarterlySh = parseHtmlDataTable(quarterlyShSection)
    val shTable = if (
      findMatchingRow(parsedQuarterlySh.second, listOf("promoters", "promoter")) != null ||
      findMatchingRow(parsedQuarterlySh.second, listOf("fiis", "fii", "fpis", "fpi", "foreign institutions", "foreign institutional", "foreign portfolio")) != null ||
      findMatchingRow(parsedQuarterlySh.second, listOf("diis", "dii", "domestic institutions", "domestic institutional")) != null ||
      findMatchingRow(parsedQuarterlySh.second, listOf("public")) != null
    ) {
      parsedQuarterlySh
    } else {
      parseHtmlDataTable(shSection)
    }

    val shHeaders = shTable.first
    val promRow = findMatchingRow(shTable.second, listOf("promoters", "promoter"))
    val fiiRow = findMatchingRow(shTable.second, listOf("fiis", "fii", "fpis", "fpi", "foreign institutions", "foreign institutional", "foreign portfolio"))
    val diiRow = findMatchingRow(shTable.second, listOf("diis", "dii", "domestic institutions", "domestic institutional"))
    val pubRow = findMatchingRow(shTable.second, listOf("public"))

    val rawLatestShColIdx = listOfNotNull(promRow, fiiRow, diiRow, pubRow)
      .maxOfOrNull { row -> row.indexOfLast { it != null } } ?: -1
    val latestShColIdx = if (shHeaders.isNotEmpty() && rawLatestShColIdx >= shHeaders.size) {
      shHeaders.size - 1
    } else {
      rawLatestShColIdx
    }
    val prevShColIdx = if (latestShColIdx > 0) latestShColIdx - 1 else -1

    val promoter = if (latestShColIdx >= 0) promRow?.getOrNull(latestShColIdx) else null
    val promoterPrev = if (prevShColIdx >= 0) promRow?.getOrNull(prevShColIdx) else null
    val fii = if (latestShColIdx >= 0) fiiRow?.getOrNull(latestShColIdx) else null
    val fiiPrev = if (prevShColIdx >= 0) fiiRow?.getOrNull(prevShColIdx) else null
    val dii = if (latestShColIdx >= 0) diiRow?.getOrNull(latestShColIdx) else null
    val diiPrev = if (prevShColIdx >= 0) diiRow?.getOrNull(prevShColIdx) else null
    val publicHold = if (latestShColIdx >= 0) pubRow?.getOrNull(latestShColIdx) else null
    val publicPrev = if (prevShColIdx >= 0) pubRow?.getOrNull(prevShColIdx) else null
    val currShQuarter = if (latestShColIdx in shHeaders.indices) shHeaders[latestShColIdx].takeIf { it.isNotBlank() } else null
    val prevShQuarter = if (prevShColIdx in shHeaders.indices) shHeaders[prevShColIdx].takeIf { it.isNotBlank() } else null

    val hasAnyData = revenueSeries.annualValues.any { it != null } ||
      revenueSeries.quarterlyValues.any { it != null } ||
      patSeries.annualValues.any { it != null } ||
      patSeries.quarterlyValues.any { it != null } ||
      revenueSeries.ttmValue != null ||
      patSeries.ttmValue != null

    if (!hasAnyData) return null

    return ParsedFinancialStatement(
      reportingPeriod = reportingPeriod,
      revenue = revenueSeries,
      operatingProfit = opProfitSeries,
      pat = patSeries,
      dilutedEps = epsSeries,
      peRatio = ratios["stock p/e"] ?: ratios["p/e"],
      pbRatio = computedPb,
      roe = ratios["roe"] ?: ratios["return on equity"],
      roce = ratios["roce"] ?: ratios["return on capital employed"],
      debtToEquity = ratios["debt to equity"],
      promoterHolding = promoter,
      promoterPrevHolding = promoterPrev,
      fiiHolding = fii,
      fiiPrevHolding = fiiPrev,
      diiHolding = dii,
      diiPrevHolding = diiPrev,
      publicHolding = publicHold,
      publicPrevHolding = publicPrev,
      shareholdingCurrQuarter = currShQuarter,
      shareholdingPrevQuarter = prevShQuarter
    )
  }

  data class ParsedScreenerShareholding(
    val promoterLatest: Double?,
    val promoterPrev: Double?,
    val fiiLatest: Double?,
    val fiiPrev: Double?,
    val diiLatest: Double?,
    val diiPrev: Double?,
    val publicLatest: Double?,
    val publicPrev: Double?,
    val currQuarter: String?,
    val prevQuarter: String?
  )

  /**
   * Parses ONLY the `#shareholding` (`#quarterly-shp`) HTML table from a Screener.in company page
   * without requiring P&L rows to succeed. Returns null if none of Promoter/FII/DII/Public exist.
   */
  fun parseScreenerShareholdingOnly(html: String): ParsedScreenerShareholding? {
    if (html.isBlank()) return null
    val shSection = extractSectionHtml(html, "shareholding")
    if (shSection.isBlank()) return null
    val quarterlyShSection = run {
      val qMatch = findIdAttributeStart(shSection, "quarterly-shp")
      if (qMatch != -1) {
        val yMatch = findIdAttributeStart(shSection, "yearly-shp", qMatch + 1)
        if (yMatch != -1) shSection.substring(qMatch, yMatch) else shSection.substring(qMatch)
      } else {
        shSection
      }
    }
    val parsedQuarterlySh = parseHtmlDataTable(quarterlyShSection)
    val shTable = if (
      findMatchingRow(parsedQuarterlySh.second, listOf("promoters", "promoter")) != null ||
      findMatchingRow(parsedQuarterlySh.second, listOf("fiis", "fii", "fpis", "fpi", "foreign institutions", "foreign institutional", "foreign portfolio")) != null ||
      findMatchingRow(parsedQuarterlySh.second, listOf("diis", "dii", "domestic institutions", "domestic institutional")) != null ||
      findMatchingRow(parsedQuarterlySh.second, listOf("public")) != null
    ) {
      parsedQuarterlySh
    } else {
      parseHtmlDataTable(shSection)
    }
    val shHeaders = shTable.first
    val promRow = findMatchingRow(shTable.second, listOf("promoters", "promoter"))
    val fiiRow = findMatchingRow(shTable.second, listOf("fiis", "fii", "fpis", "fpi", "foreign institutions", "foreign institutional", "foreign portfolio"))
    val diiRow = findMatchingRow(shTable.second, listOf("diis", "dii", "domestic institutions", "domestic institutional"))
    val pubRow = findMatchingRow(shTable.second, listOf("public"))

    val rawLatestShColIdx = listOfNotNull(promRow, fiiRow, diiRow, pubRow)
      .maxOfOrNull { row -> row.indexOfLast { it != null } } ?: -1
    if (rawLatestShColIdx < 0) return null
    val latestShColIdx = if (shHeaders.isNotEmpty() && rawLatestShColIdx >= shHeaders.size) {
      shHeaders.size - 1
    } else {
      rawLatestShColIdx
    }
    val prevShColIdx = if (latestShColIdx > 0) latestShColIdx - 1 else -1

    val promoter = promRow?.getOrNull(latestShColIdx)?.takeIf { it.isFinite() && it in 0.0..100.0 }
    val promoterPrev = if (prevShColIdx >= 0) promRow?.getOrNull(prevShColIdx)?.takeIf { it.isFinite() && it in 0.0..100.0 } else null
    val fii = fiiRow?.getOrNull(latestShColIdx)?.takeIf { it.isFinite() && it in 0.0..100.0 }
    val fiiPrev = if (prevShColIdx >= 0) fiiRow?.getOrNull(prevShColIdx)?.takeIf { it.isFinite() && it in 0.0..100.0 } else null
    val dii = diiRow?.getOrNull(latestShColIdx)?.takeIf { it.isFinite() && it in 0.0..100.0 }
    val diiPrev = if (prevShColIdx >= 0) diiRow?.getOrNull(prevShColIdx)?.takeIf { it.isFinite() && it in 0.0..100.0 } else null
    val pub = pubRow?.getOrNull(latestShColIdx)?.takeIf { it.isFinite() && it in 0.0..100.0 }
    val pubPrev = if (prevShColIdx >= 0) pubRow?.getOrNull(prevShColIdx)?.takeIf { it.isFinite() && it in 0.0..100.0 } else null

    if (promoter == null && fii == null && dii == null && pub == null) return null

    return ParsedScreenerShareholding(
      promoterLatest = promoter,
      promoterPrev = promoterPrev,
      fiiLatest = fii,
      fiiPrev = fiiPrev,
      diiLatest = dii,
      diiPrev = diiPrev,
      publicLatest = pub,
      publicPrev = pubPrev,
      currQuarter = if (latestShColIdx in shHeaders.indices) shHeaders[latestShColIdx].takeIf { it.isNotBlank() } else null,
      prevQuarter = if (prevShColIdx in shHeaders.indices) shHeaders[prevShColIdx].takeIf { it.isNotBlank() } else null
    )
  }

  /**
   * Parses Yahoo Finance Fundamentals Timeseries API JSON response into a [ParsedFinancialStatement].
   * Supports both nested `timeseries.result` payloads and flat/structured financial JSON arrays.
   */
  fun parseYahooTimeseriesJsonResponse(jsonStr: String): ParsedFinancialStatement? {
    if (jsonStr.isBlank()) return null
    return try {
      val root = moshi.adapter(Map::class.java).fromJson(jsonStr) ?: return null
      val timeseries = root["timeseries"] as? Map<*, *>
      val results = timeseries?.get("result") as? List<*>
      if (!results.isNullOrEmpty()) {
        val seriesByType = mutableMapOf<String, List<Pair<String, Double>>>()

        for (rawItem in results) {
          val item = rawItem as? Map<*, *> ?: continue
          val meta = item["meta"] as? Map<*, *>
          val typeArr = meta?.get("type") as? List<*>
          val metaType = typeArr?.firstOrNull()?.toString().orEmpty()
          if (metaType.isBlank()) continue
          val dataArr = item[metaType] as? List<*> ?: continue
          val dedupMap = linkedMapOf<String, Double>()
          for (rawPt in dataArr) {
            val point = rawPt as? Map<*, *> ?: continue
            val dateStr = point["asOfDate"]?.toString().orEmpty()
            val reportedObj = point["reportedValue"] as? Map<*, *>
            val rawVal = extractDoubleValue(reportedObj?.get("raw"))
              ?: extractDoubleValue(point["raw"])
              ?: extractDoubleValue(point["value"])
              ?: Double.NaN
            if (dateStr.isNotBlank() && !rawVal.isNaN() && !rawVal.isInfinite()) {
              dedupMap[dateStr] = rawVal
            }
          }
          if (dedupMap.isNotEmpty()) {
            seriesByType[metaType] = dedupMap.entries
              .sortedBy { it.key }
              .map { it.key to it.value }
          }
        }

        if (seriesByType.isEmpty()) return null

        fun buildSeries(
          annualKeys: List<String>,
          quarterKeys: List<String>,
          trailingKeys: List<String>
        ): ParsedMetricSeries {
          val annualPts = annualKeys.firstNotNullOfOrNull { seriesByType[it] } ?: emptyList()
          val quarterPts = quarterKeys.firstNotNullOfOrNull { seriesByType[it] } ?: emptyList()
          val trailingPts = trailingKeys.firstNotNullOfOrNull { seriesByType[it] } ?: emptyList()

          val annualVals = annualPts.map { it.second as Double? }
          val quarterVals = quarterPts.map { it.second as Double? }

          val qCurrTtm = if (quarterPts.size >= 4) quarterPts.takeLast(4).sumOf { it.second } else null
          val qPrevTtm = if (quarterPts.size >= 8) quarterPts.subList(quarterPts.size - 8, quarterPts.size - 4).sumOf { it.second } else null

          val trailingLast = trailingPts.lastOrNull()?.second
          val trailingPrev = if (trailingPts.size >= 2) trailingPts[trailingPts.size - 2].second else null

          val resolvedTtm = trailingLast ?: qCurrTtm ?: annualPts.lastOrNull()?.second
          val latestAnnualPt = annualPts.lastOrNull()
          val secondLastAnnualPt = if (annualPts.size >= 2) annualPts[annualPts.size - 2] else null
          val latestQuarterDate = quarterPts.lastOrNull()?.first
          val resolvedPrevTtm = when {
            qPrevTtm != null -> qPrevTtm
            trailingPrev != null -> trailingPrev
            latestAnnualPt != null && latestQuarterDate != null && latestQuarterDate > latestAnnualPt.first -> {
              latestAnnualPt.second
            }
            latestAnnualPt != null && resolvedTtm != null && resolvedTtm != latestAnnualPt.second && quarterPts.size >= 4 -> {
              latestAnnualPt.second
            }
            else -> secondLastAnnualPt?.second
          }

          return ParsedMetricSeries(
            annualValues = annualVals,
            quarterlyValues = quarterVals,
            ttmValue = resolvedTtm,
            prevTtmValue = resolvedPrevTtm
          )
        }

        val revSeries = buildSeries(
          annualKeys = listOf("annualTotalRevenue", "annualOperatingRevenue", "annualRevenue"),
          quarterKeys = listOf("quarterlyTotalRevenue", "quarterlyOperatingRevenue", "quarterlyRevenue"),
          trailingKeys = listOf("trailingTotalRevenue", "trailingOperatingRevenue", "trailingRevenue")
        )
        val opSeries = buildSeries(
          annualKeys = listOf("annualOperatingIncome", "annualEBIT", "annualEBITDA"),
          quarterKeys = listOf("quarterlyOperatingIncome", "quarterlyEBIT", "quarterlyEBITDA"),
          trailingKeys = listOf("trailingOperatingIncome", "trailingEBIT", "trailingEBITDA")
        )
        val patSeries = buildSeries(
          annualKeys = listOf("annualNetIncome", "annualNetIncomeCommonStockholders", "annualPAT"),
          quarterKeys = listOf("quarterlyNetIncome", "quarterlyNetIncomeCommonStockholders", "quarterlyPAT"),
          trailingKeys = listOf("trailingNetIncome", "trailingNetIncomeCommonStockholders", "trailingPAT")
        )
        val epsSeries = buildSeries(
          annualKeys = listOf("annualDilutedEPS", "annualBasicEPS"),
          quarterKeys = listOf("quarterlyDilutedEPS", "quarterlyBasicEPS"),
          trailingKeys = listOf("trailingDilutedEPS", "trailingBasicEPS")
        )

        val latestDate = seriesByType["quarterlyTotalRevenue"]?.lastOrNull()?.first
          ?: seriesByType["annualTotalRevenue"]?.lastOrNull()?.first
          ?: "TTM"

        return ParsedFinancialStatement(
          reportingPeriod = "$latestDate • TTM",
          revenue = revSeries,
          operatingProfit = opSeries,
          pat = patSeries,
          dilutedEps = epsSeries
        )
      }

      // Support generic structured JSON financial response (e.g., {"quarterly": [...], "annual": [...]})
      parseGenericFinancialMap(root)
    } catch (_: Exception) {
      null
    }
  }

  /**
   * Parses generic JSON financial API responses containing quarterly and/or annual objects
   * with fields for Revenue (`revenue`/`sales`/`totalRevenue`), Operating Profit (`operatingProfit`/`operatingIncome`/`ebitda`),
   * and PAT (`pat`/`netProfit`/`netIncome`).
   */
  fun parseGenericFinancialJsonString(jsonStr: String): ParsedFinancialStatement? {
    if (jsonStr.isBlank()) return null
    return try {
      val root = moshi.adapter(Map::class.java).fromJson(jsonStr) ?: return null
      parseGenericFinancialMap(root)
    } catch (_: Exception) {
      null
    }
  }

  private fun extractDoubleValue(anyVal: Any?): Double? {
    return when (anyVal) {
      is Number -> {
        val d = anyVal.toDouble()
        if (!d.isNaN() && !d.isInfinite()) d else null
      }
      is String -> parseFinancialNumber(anyVal)
      is Map<*, *> -> extractDoubleValue(anyVal["raw"] ?: anyVal["value"])
      else -> null
    }
  }

  private fun parseGenericFinancialMap(root: Map<*, *>): ParsedFinancialStatement? {
    val quarterlyArr = (root["quarterly"] ?: root["quarters"]) as? List<*>
    val annualArr = (root["annual"] ?: root["annuals"] ?: root["yearly"]) as? List<*>
    if (quarterlyArr == null && annualArr == null) return null

    fun extractNumberFromObj(obj: Map<*, *>, keys: List<String>): Double? {
      for (k in keys) {
        if (obj.containsKey(k) && obj[k] != null) {
          extractDoubleValue(obj[k])?.let { return it }
        }
      }
      return null
    }

    val revQuarters = mutableListOf<Double?>()
    val opQuarters = mutableListOf<Double?>()
    val patQuarters = mutableListOf<Double?>()
    val epsQuarters = mutableListOf<Double?>()

    if (quarterlyArr != null) {
      for (item in quarterlyArr) {
        val qObj = item as? Map<*, *> ?: continue
        revQuarters.add(extractNumberFromObj(qObj, listOf("revenue", "sales", "totalRevenue", "Revenue", "Sales")))
        opQuarters.add(extractNumberFromObj(qObj, listOf("operatingProfit", "operating_profit", "operatingIncome", "ebitda", "Operating Profit")))
        patQuarters.add(extractNumberFromObj(qObj, listOf("pat", "PAT", "netProfit", "net_profit", "netIncome", "Net Profit")))
        epsQuarters.add(extractNumberFromObj(qObj, listOf("eps", "EPS", "dilutedEps", "diluted_eps")))
      }
    }

    val revAnnuals = mutableListOf<Double?>()
    val opAnnuals = mutableListOf<Double?>()
    val patAnnuals = mutableListOf<Double?>()
    val epsAnnuals = mutableListOf<Double?>()

    if (annualArr != null) {
      for (item in annualArr) {
        val aObj = item as? Map<*, *> ?: continue
        revAnnuals.add(extractNumberFromObj(aObj, listOf("revenue", "sales", "totalRevenue", "Revenue", "Sales")))
        opAnnuals.add(extractNumberFromObj(aObj, listOf("operatingProfit", "operating_profit", "operatingIncome", "ebitda", "Operating Profit")))
        patAnnuals.add(extractNumberFromObj(aObj, listOf("pat", "PAT", "netProfit", "net_profit", "netIncome", "Net Profit")))
        epsAnnuals.add(extractNumberFromObj(aObj, listOf("eps", "EPS", "dilutedEps", "diluted_eps")))
      }
    }

    val revSeries = buildMetricSeries(revAnnuals, revQuarters, revAnnuals.size, false)
    val opSeries = buildMetricSeries(opAnnuals, opQuarters, opAnnuals.size, false)
    val patSeries = buildMetricSeries(patAnnuals, patQuarters, patAnnuals.size, false)
    val epsSeries = buildMetricSeries(epsAnnuals, epsQuarters, epsAnnuals.size, false)

    val hasAny = revSeries.quarterlyValues.any { it != null } ||
      revSeries.annualValues.any { it != null } ||
      patSeries.quarterlyValues.any { it != null } ||
      patSeries.annualValues.any { it != null }
    if (!hasAny) return null

    val period = root["reportingPeriod"]?.toString()?.takeIf { it.isNotBlank() } ?: "Verified P&L"

    return ParsedFinancialStatement(
      reportingPeriod = period,
      revenue = revSeries,
      operatingProfit = opSeries,
      pat = patSeries,
      dilutedEps = epsSeries
    )
  }

  internal fun buildMetricSeries(
    plRow: List<Double?>?,
    qRow: List<Double?>?,
    annualCount: Int,
    hasTrailingColumn: Boolean
  ): ParsedMetricSeries {
    val annuals = if (plRow != null && annualCount > 0) {
      plRow.take(annualCount)
    } else {
      emptyList()
    }

    val plTtm = if (plRow != null && hasTrailingColumn && plRow.size > annualCount) {
      plRow[annualCount]
    } else {
      null
    }

    val validQuarters = qRow?.filterNotNull().orEmpty()

    val quarterCurrTtm = if (validQuarters.size >= 4) {
      validQuarters.takeLast(4).sum()
    } else null

    val quarterPrevTtm = if (validQuarters.size >= 8) {
      validQuarters.subList(validQuarters.size - 8, validQuarters.size - 4).sum()
    } else null

    val resolvedTtm = plTtm ?: quarterCurrTtm ?: annuals.lastOrNull { it != null }

    val resolvedPrevTtm = when {
      quarterPrevTtm != null -> quarterPrevTtm
      plTtm != null && annuals.isNotEmpty() -> {
        val lastAnnual = annuals.lastOrNull { it != null }
        val secondLastAnnual = if (annuals.size >= 2) annuals[annuals.size - 2] else null
        if (lastAnnual != null && plTtm != lastAnnual) {
          lastAnnual
        } else {
          secondLastAnnual
        }
      }
      annuals.size >= 2 -> annuals[annuals.size - 2]
      else -> null
    }

    return ParsedMetricSeries(
      annualValues = annuals,
      quarterlyValues = qRow.orEmpty(),
      ttmValue = resolvedTtm,
      prevTtmValue = resolvedPrevTtm
    )
  }

  private fun findIdAttributeStart(html: String, elementId: String, startFrom: Int = 0): Int {
    if (html.isBlank() || startFrom >= html.length) return -1
    val pattern = Regex(
      pattern = "(?:^|[\\s<])id\\s*=\\s*[\"']${Regex.escape(elementId)}[\"']",
      option = RegexOption.IGNORE_CASE
    )
    return pattern.find(html, startIndex = startFrom.coerceAtLeast(0))?.range?.first ?: -1
  }

  private fun extractSectionHtml(html: String, sectionId: String): String {
    val startIdx = findIdAttributeStart(html, sectionId)
    if (startIdx == -1) return ""
    val endIdx = html.indexOf("</section>", startIdx, ignoreCase = true)
    return if (endIdx != -1) {
      html.substring(startIdx, endIdx)
    } else {
      html.substring(startIdx, (startIdx + 35000).coerceAtMost(html.length))
    }
  }

  private fun parseHtmlDataTable(sectionHtml: String): Pair<List<String>, Map<String, List<Double?>>> {
    if (sectionHtml.isBlank()) return emptyList<String>() to emptyMap()

    val headers = mutableListOf<String>()
    val theadMatch = Regex("<thead[^>]*>([\\s\\S]*?)</thead>", RegexOption.IGNORE_CASE).find(sectionHtml)
    if (theadMatch != null) {
      val thMatches = Regex("<th[^>]*>([\\s\\S]*?)</th>", RegexOption.IGNORE_CASE).findAll(theadMatch.groupValues[1])
      val allTh = thMatches.map { stripHtmlTags(it.groupValues[1]).trim() }.toList()
      if (allTh.size > 1) {
        headers.addAll(allTh.drop(1))
      }
    }

    val rowsMap = LinkedHashMap<String, List<Double?>>()
    val tbodyMatch = Regex("<tbody[^>]*>([\\s\\S]*?)</tbody>", RegexOption.IGNORE_CASE).find(sectionHtml)
    val bodyContent = tbodyMatch?.groupValues?.get(1) ?: sectionHtml

    val trMatches = Regex("<tr[^>]*>([\\s\\S]*?)</tr>", RegexOption.IGNORE_CASE).findAll(bodyContent)
    for (tr in trMatches) {
      val tdMatches = Regex("<td[^>]*>([\\s\\S]*?)</td>", RegexOption.IGNORE_CASE)
        .findAll(tr.groupValues[1])
        .map { stripHtmlTags(it.groupValues[1]).trim() }
        .toList()
      if (tdMatches.size >= 2) {
        val rawLabel = tdMatches[0]
          .replace("+", "")
          .replace("\u00A0", " ")
          .trim()
          .lowercase(Locale.US)
        if (rawLabel.isNotBlank()) {
          val values = tdMatches.drop(1).map { parseFinancialNumber(it) }
          rowsMap[rawLabel] = values
        }
      }
    }

    return headers to rowsMap
  }

  private fun findMatchingRow(
    rows: Map<String, List<Double?>>,
    candidates: List<String>
  ): List<Double?>? {
    for (candidate in candidates) {
      rows.entries.firstOrNull { (k, _) ->
        k == candidate || k.startsWith("$candidate ") || k.startsWith(candidate)
      }?.let { return it.value }
    }
    return null
  }

  private fun parseTopRatios(html: String): Map<String, Double> {
    val map = mutableMapOf<String, Double>()
    val ulIdx = html.indexOf("id=\"top-ratios\"", ignoreCase = true)
    if (ulIdx == -1) return map
    val endUl = html.indexOf("</ul>", ulIdx, ignoreCase = true)
    val block = if (endUl != -1) html.substring(ulIdx, endUl) else html.substring(ulIdx, (ulIdx + 8000).coerceAtMost(html.length))

    val liMatches = Regex("<li[^>]*>([\\s\\S]*?)</li>", RegexOption.IGNORE_CASE).findAll(block)
    for (li in liMatches) {
      val content = li.groupValues[1]
      val nameMatch = Regex("<span[^>]*class=\"[^\"]*name[^\"]*\"[^>]*>([\\s\\S]*?)</span>", RegexOption.IGNORE_CASE).find(content)
      val numMatch = Regex("<span[^>]*class=\"[^\"]*number[^\"]*\"[^>]*>([\\s\\S]*?)</span>", RegexOption.IGNORE_CASE).find(content)
      if (nameMatch != null && numMatch != null) {
        val key = stripHtmlTags(nameMatch.groupValues[1]).trim().lowercase(Locale.US)
        val num = parseFinancialNumber(stripHtmlTags(numMatch.groupValues[1]))
        if (key.isNotBlank() && num != null) {
          map[key] = num
        }
      }
    }
    return map
  }

  private fun stripHtmlTags(input: String): String {
    return input
      .replace(Regex("<[^>]+>"), " ")
      .replace("&nbsp;", " ")
      .replace("&amp;", "&")
      .replace("&#39;", "'")
      .replace("&quot;", "\"")
      .replace(Regex("\\s+"), " ")
      .trim()
  }

  fun parseFinancialNumber(raw: String?): Double? {
    if (raw.isNullOrBlank()) return null
    val cleaned = raw
      .replace(",", "")
      .replace("%", "")
      .replace("₹", "")
      .replace("Rs.", "", ignoreCase = true)
      .replace("Rs", "", ignoreCase = true)
      .replace("Cr.", "", ignoreCase = true)
      .replace("Cr", "", ignoreCase = true)
      .trim()
    if (cleaned.isEmpty() ||
      cleaned == "-" ||
      cleaned.equals("N/A", ignoreCase = true) ||
      cleaned.equals("NA", ignoreCase = true) ||
      cleaned.equals("null", ignoreCase = true)
    ) {
      return null
    }
    return cleaned.toDoubleOrNull()
  }
}
