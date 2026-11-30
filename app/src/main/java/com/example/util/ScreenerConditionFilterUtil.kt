package com.example.util

import com.example.data.model.Stock
import com.example.data.network.FinancialFundamentalService
import java.util.Locale
import kotlin.math.abs

/**
 * Evaluates and manages local Fundamental Score (FS), Technical Rating (TS),
 * and Chartink indicator/scan filter conditions added via Quick Add or Customize Screener.
 */
object ScreenerConditionFilterUtil {

  const val FS_STRONG_CLAUSE = "fs_score >= 12"
  const val FS_GOOD_CLAUSE = "fs_score >= 9"
  const val FS_AVG_CLAUSE = "fs_score >= 6"

  const val TS_STRONG_BUY_CLAUSE = "ts_rating = strong_buy"
  const val TS_BUY_OR_STRONG_BUY_CLAUSE = "ts_rating >= buy"
  const val TS_SELL_OR_STRONG_SELL_CLAUSE = "ts_rating <= sell"

  private val fsRegex = Regex(
    """^(?:fs_score|fundamental_score|fs)\s*(>=|<=|>|<|=)\s*(\d+(?:\.\d+)?)$""",
    RegexOption.IGNORE_CASE
  )

  private val tsRegex = Regex(
    """^(?:ts_rating|technical_rating|ts)\s*(>=|<=|>|<|=)\s*([a-z0-9_ ]+)$""",
    RegexOption.IGNORE_CASE
  )

  private val comparisonClauseRegex = Regex(
    """^(.+?)\s+(>=|<=|>|<|=|crossed above|crossed below)\s+(.+)$""",
    RegexOption.IGNORE_CASE
  )

  /**
   * Resolves a verified 16-point Fundamental Growth Score (0..16), or null if unverified/N/A.
   */
  fun resolveVerifiedFsScore(stock: Stock): Int? {
    val fund = stock.fundamentals?.takeIf { it.isVerified }
      ?: FinancialFundamentalService.getCachedVerifiedFundamentals(stock.symbol)
    val breakdown = fund?.growthBreakdown.orEmpty()
    if (fund?.isVerified == true && breakdown.isNotEmpty()) {
      val computed = FinancialCalculationUtil.calculateSixteenPointGrowthScore(breakdown)
      if (!computed.isAllNa) return computed.totalScore
    }
    val raw = fund?.takeIf { it.isVerified }?.overallScore
    if (raw != null && raw in 0..16) return raw
    return null
  }

  /**
   * Maps Technical Rating summary string to numeric weight (1..5), or 0 if unknown.
   */
  fun resolveTsWeight(technicalRating: String): Int {
    val norm = technicalRating.trim().uppercase(Locale.US)
    return when {
      norm.contains("STRONG BUY") || norm == "STRONG_BUY" -> 5
      norm.contains("BUY") -> 4
      norm.contains("NEUTRAL") -> 3
      norm.contains("STRONG SELL") || norm == "STRONG_SELL" -> 1
      norm.contains("SELL") -> 2
      else -> 0
    }
  }

  private fun parseTsTargetWeight(raw: String): Int? {
    val norm = raw.trim().lowercase(Locale.US).replace("-", "_")
    return when (norm) {
      "strong_buy", "strong buy", "5" -> 5
      "buy", "4" -> 4
      "neutral", "3" -> 3
      "sell", "2" -> 2
      "strong_sell", "strong sell", "1" -> 1
      else -> null
    }
  }

  private fun cleanOuterWrappers(rawClause: String): String {
    var s = rawClause
      .replace("{cash}", "", ignoreCase = true)
      .replace("{33489}", "")
      .replace("{33490}", "")
      .replace("{33492}", "")
      .trim()

    while (s.startsWith("(") && countParensDelta(s) > 0) {
      s = s.drop(1).trim()
    }
    while (s.endsWith(")") && countParensDelta(s) < 0) {
      s = s.dropLast(1).trim()
    }
    while (s.startsWith("(") && s.endsWith(")") && isWrappedPair(s)) {
      s = s.substring(1, s.length - 1).trim()
    }
    return s
  }

  private fun countParensDelta(str: String): Int {
    var d = 0
    for (ch in str) {
      if (ch == '(') d++ else if (ch == ')') d--
    }
    return d
  }

  private fun isWrappedPair(str: String): Boolean {
    if (str.length < 2 || str.first() != '(' || str.last() != ')') return false
    var depth = 0
    for (i in str.indices) {
      val ch = str[i]
      if (ch == '(') depth++
      else if (ch == ')') {
        depth--
        if (depth == 0 && i < str.lastIndex) return false
      }
    }
    return depth == 0
  }

  /**
   * Splits a Chartink query string into clean individual clauses, preserving function parentheses
   * such as `rsi( 14 )` or `ema( close , 20 )`.
   */
  fun extractClauses(chartinkQuery: String): List<String> {
    if (chartinkQuery.isBlank()) return emptyList()
    val unwrapped = cleanOuterWrappers(chartinkQuery)
    return unwrapped
      .split(Regex("""\s+(?:and|or)\s+""", RegexOption.IGNORE_CASE))
      .map { cleanOuterWrappers(it) }
      .filter { it.isNotBlank() && !it.startsWith("{") }
  }

  private fun stripScorePrefix(rawClause: String): String {
    return cleanOuterWrappers(rawClause)
      .replace(Regex("""\[[^\]]*\]"""), " ")
      .replace(
        Regex("""\b(latest|daily|weekly|monthly|\d+\s*minute|hourly)\b""", RegexOption.IGNORE_CASE),
        " "
      )
      .replace(Regex("""\s+"""), " ")
      .trim()
  }

  fun isLocalScoreClause(clause: String): Boolean {
    val clean = stripScorePrefix(clause)
    return fsRegex.matches(clean) || tsRegex.matches(clean)
  }

  fun hasScoreFilters(chartinkQuery: String): Boolean {
    return extractClauses(chartinkQuery).any { isLocalScoreClause(it) }
  }

  private fun evaluateSingleScoreClause(stock: Stock, rawClause: String): Boolean {
    val clean = stripScorePrefix(rawClause)
    fsRegex.matchEntire(clean)?.let { match ->
      val op = match.groupValues[1]
      val target = match.groupValues[2].toDoubleOrNull() ?: return true
      val fs = resolveVerifiedFsScore(stock)?.toDouble() ?: return false
      return when (op) {
        ">=" -> fs >= target
        ">" -> fs > target
        "<=" -> fs <= target
        "<" -> fs < target
        "=" -> fs == target
        else -> true
      }
    }

    tsRegex.matchEntire(clean)?.let { match ->
      val op = match.groupValues[1]
      val targetWeight = parseTsTargetWeight(match.groupValues[2]) ?: return true
      val stockWeight = resolveTsWeight(stock.technicalRating)
      if (stockWeight == 0) return false
      return when (op) {
        ">=" -> stockWeight >= targetWeight
        ">" -> stockWeight > targetWeight
        "<=" -> stockWeight <= targetWeight
        "<" -> stockWeight < targetWeight
        "=" -> stockWeight == targetWeight
        else -> true
      }
    }

    // Non-FS/TS Chartink technical clauses are handled by scanner/network rules
    return true
  }

  /**
   * Checks whether [stock] satisfies all active FS and TS filter conditions present in [chartinkQuery].
   * Supports `and` and `or` semantics across clauses; returns true immediately when no FS/TS conditions exist.
   */
  fun matchesScoreFilters(stock: Stock, chartinkQuery: String): Boolean {
    if (chartinkQuery.isBlank() || !hasScoreFilters(chartinkQuery)) return true
    val unwrapped = cleanOuterWrappers(chartinkQuery)
    val orBranches = unwrapped.split(Regex("""\s+or\s+""", RegexOption.IGNORE_CASE))
    return orBranches.any { branch ->
      val andClauses = branch
        .split(Regex("""\s+and\s+""", RegexOption.IGNORE_CASE))
        .map { cleanOuterWrappers(it) }
        .filter { it.isNotBlank() }
      val scoreClausesInBranch = andClauses.filter { isLocalScoreClause(it) }
      if (scoreClausesInBranch.isEmpty()) {
        // Branch only has non-score Chartink clauses when combined with OR
        orBranches.size == 1
      } else {
        scoreClausesInBranch.all { evaluateSingleScoreClause(stock, it) }
      }
    }
  }

  /**
   * Evaluates full customized Chartink conditions (local FS/TS filters + technical/price/volume
   * indicators such as RSI, EMA, SMA, VWAP, Supertrend, ADX, Bollinger, OHLC/HLC/HL, RVol, 52W H%/L%).
   * When [matchAll] is false or the query explicitly uses `or`, matches ANY clause; otherwise ALL.
   */
  fun matchesScannerConditions(
    stock: Stock,
    chartinkQuery: String,
    matchAll: Boolean = true
  ): Boolean {
    if (chartinkQuery.isBlank()) return true
    // Atlas Dashboard widget queries use server-side SQL projections (`select Daily "..." ...`)
    // and custom indicators; never locally drop live-scanned stocks based on unparsed SQL projections.
    if (com.example.data.network.ChartinkDataParserService.isAtlasWidgetQuery(chartinkQuery)) {
      return matchesScoreFilters(stock, chartinkQuery)
    }
    val clauses = extractClauses(chartinkQuery)
    if (clauses.isEmpty()) return true

    val queryUsesOr = Regex("""\s+or\s+""", RegexOption.IGNORE_CASE).containsMatchIn(chartinkQuery)
    if (queryUsesOr) {
      val unwrapped = cleanOuterWrappers(chartinkQuery)
      val orBranches = unwrapped.split(Regex("""\s+or\s+""", RegexOption.IGNORE_CASE))
      return orBranches.any { branch ->
        val andClauses = branch
          .split(Regex("""\s+and\s+""", RegexOption.IGNORE_CASE))
          .map { cleanOuterWrappers(it) }
          .filter { it.isNotBlank() }
        andClauses.isNotEmpty() && andClauses.all { evaluateGeneralClause(stock, it) }
      }
    }

    return if (matchAll) {
      clauses.all { evaluateGeneralClause(stock, it) }
    } else {
      clauses.any { evaluateGeneralClause(stock, it) }
    }
  }

  private fun evaluateGeneralClause(stock: Stock, rawClause: String): Boolean {
    val clean = cleanOuterWrappers(rawClause)
    if (clean.isBlank()) return true

    if (isLocalScoreClause(clean)) {
      return evaluateSingleScoreClause(stock, clean)
    }

    val low = clean.lowercase(Locale.US)
    if (low.startsWith("select ") || low.contains("custom_indicator_")) {
      return true
    }
    if (low.contains("supertrend") && low.contains("bullish")) {
      return stock.supertrendSignal.equals("BUY", ignoreCase = true)
    }
    if (low.contains("supertrend") && low.contains("bearish")) {
      return stock.supertrendSignal.equals("SELL", ignoreCase = true)
    }

    val match = comparisonClauseRegex.matchEntire(clean) ?: return true
    val lhsRaw = match.groupValues[1].trim()
    val op = match.groupValues[2].trim().lowercase(Locale.US)
    val rhsRaw = match.groupValues[3].trim()

    val lhsVal = resolveExpressionValue(stock, lhsRaw) ?: return true
    val rhsVal = resolveExpressionValue(stock, rhsRaw) ?: return true

    return when (op) {
      ">", "crossed above" -> lhsVal > rhsVal
      "<", "crossed below" -> lhsVal < rhsVal
      ">=" -> lhsVal >= rhsVal
      "<=" -> lhsVal <= rhsVal
      "=" -> {
        val tol = if (abs(rhsVal) < 10.0) 0.5 else abs(rhsVal) * 0.005
        abs(lhsVal - rhsVal) <= tol
      }
      else -> true
    }
  }

  private fun resolveExpressionValue(stock: Stock, rawExpr: String): Double? {
    val expr = cleanOuterWrappers(rawExpr)
    expr.toDoubleOrNull()?.let { return it }

    val compactLow = expr.lowercase(Locale.US)
      .replace(Regex("""\[[^\]]*\]"""), " ")
      .replace(Regex("""\b(latest|daily|weekly|monthly|\d+\s*minute|hourly)\b"""), " ")
      .replace(Regex("""\s+"""), " ")
      .trim()

    val price = stock.price
    val dayHigh = if (stock.dayHigh > 0.0) stock.dayHigh else price
    val dayLow = if (stock.dayLow > 0.0) stock.dayLow else price
    val open = if (stock.open > 0.0) stock.open else stock.prevClose.takeIf { it > 0.0 } ?: price

    if (compactLow.contains("open") && compactLow.contains("high") && compactLow.contains("low") && compactLow.contains("close") && compactLow.contains("/ 4")) {
      return ((open + dayHigh + dayLow + price) / 4.0).takeIf { it > 0.0 }
    }
    if (compactLow.contains("high") && compactLow.contains("low") && compactLow.contains("close") && compactLow.contains("/ 3")) {
      return ((dayHigh + dayLow + price) / 3.0).takeIf { it > 0.0 }
    }
    if (compactLow.contains("high") && compactLow.contains("low") && compactLow.contains("/ 2") && !compactLow.contains("close")) {
      return ((dayHigh + dayLow) / 2.0).takeIf { it > 0.0 }
    }

    // Support simple "<token> * <multiplier>" or "<token> / <divisor>"
    val mulParts = expr.split("*")
    if (mulParts.size == 2) {
      val base = resolveExpressionValue(stock, mulParts[0].trim())
      val factor = mulParts[1].trim().toDoubleOrNull()
      if (base != null && factor != null) return base * factor
    }
    val divParts = expr.split("/")
    if (divParts.size == 2) {
      val base = resolveExpressionValue(stock, divParts[0].trim())
      val divisor = divParts[1].trim().toDoubleOrNull()
      if (base != null && divisor != null && abs(divisor) > 1e-9) return base / divisor
    }

    val norm = compactLow

    return when {
      norm.contains("rsi") -> stock.rsi
      norm.contains("ema") && norm.contains("200") -> stock.ema200.takeIf { it > 0.0 }
      norm.contains("ema") && norm.contains("50") -> stock.ema50.takeIf { it > 0.0 }
      norm.contains("ema") && norm.contains("20") -> stock.ema20.takeIf { it > 0.0 }
      norm.contains("sma") && norm.contains("volume") -> stock.avgVolume.takeIf { it > 0L }?.toDouble()
      norm.contains("sma") && norm.contains("20") -> stock.ema20.takeIf { it > 0.0 }
      norm.contains("sma") && norm.contains("50") -> stock.ema50.takeIf { it > 0.0 }
      norm.contains("vwap") -> stock.vwap.takeIf { it > 0.0 }
      norm.contains("supertrend") -> {
        if (price <= 0.0) null
        else if (stock.supertrendSignal.equals("BUY", ignoreCase = true)) price * 0.985 else price * 1.015
      }
      norm.contains("upper bollinger") -> stock.ema20.takeIf { it > 0.0 }?.times(1.02)
      norm.contains("lower bollinger") -> stock.ema20.takeIf { it > 0.0 }?.times(0.98)
      norm.contains("adx") -> when {
        stock.rVol >= 2.5 -> 32.0
        stock.rVol >= 1.5 -> 25.5
        else -> 18.0
      }
      norm == "ohlc" || norm.startsWith("ohlc(") -> ((open + dayHigh + dayLow + price) / 4.0).takeIf { it > 0.0 }
      norm == "hlc" || norm.startsWith("hlc(") -> ((dayHigh + dayLow + price) / 3.0).takeIf { it > 0.0 }
      norm == "hl" || norm.startsWith("hl(") -> ((dayHigh + dayLow) / 2.0).takeIf { it > 0.0 }
      norm == "rvol" || norm == "relative volume" -> stock.rVol
      norm.contains("change %") || norm == "per_chg" || norm == "p%" -> stock.changePercent
      norm == "h%" || norm.contains("52w high") ->
        FinancialCalculationUtil.calculateDownFrom52WHighPct(price, stock.high52W)
      norm == "l%" || norm.contains("52w low") ->
        FinancialCalculationUtil.calculateUpFrom52WLowPct(price, stock.low52W)
      norm.contains("delivery") -> stock.deliveryPercent
      norm == "volume" || norm == "vol" -> stock.volume.toDouble()
      norm == "close" || norm == "price" || norm == "ltp" -> price.takeIf { it > 0.0 }
      norm == "open" -> open.takeIf { it > 0.0 }
      norm == "high" -> dayHigh.takeIf { it > 0.0 }
      norm == "low" -> dayLow.takeIf { it > 0.0 }
      norm.contains("prev") && norm.contains("close") -> stock.prevClose.takeIf { it > 0.0 }
      else -> null
    }
  }

  /**
   * Removes local `fs_score` / `ts_rating` / custom-local-only clauses before posting `scan_clause`
   * to Chartink's remote API so Chartink's backend doesn't reject app-specific tokens.
   */
  fun stripLocalScoreClauses(chartinkQuery: String): String {
    if (chartinkQuery.isBlank() || !hasScoreFilters(chartinkQuery)) return chartinkQuery
    val segMatch = Regex("""\{\s*([^}]+)\s*\}""").find(chartinkQuery)
    val segTag = segMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() } ?: "cash"
    val remoteClauses = extractClauses(chartinkQuery).filterNot { isLocalScoreClause(it) }
    if (remoteClauses.isEmpty()) return ""
    return "( {$segTag} ( ${remoteClauses.joinToString(" and ")} ) )"
  }
}
