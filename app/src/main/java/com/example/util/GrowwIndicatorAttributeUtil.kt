package com.example.util

import com.example.data.network.GrowwStockItem
import com.squareup.moshi.Moshi
import java.util.Locale
import kotlin.math.abs

/**
 * Chartink-style price, derived average (OHLC, HLC, HL), 52-week extremes,
 * and technical indicator attributes supported in the Groww Screener.
 */
enum class GrowwIndicatorAttribute(
  val displayName: String,
  val shortLabel: String,
  val formulaHint: String,
  val isPercentageUnit: Boolean = false,
  val isPointUnit: Boolean = false
) {
  CLOSE("Close (LTP)", "Close", "Latest Close / LTP"),
  OPEN("Open", "Open", "Day Open price"),
  HIGH("High", "High", "Day High price"),
  LOW("Low", "Low", "Day Low price"),
  PREV_CLOSE("Prev Close", "PrevCls", "Previous session close"),
  OHLC("OHLC", "OHLC", "(Open + High + Low + Close) / 4"),
  HLC("HLC", "HLC", "(High + Low + Close) / 3"),
  HL("HL", "HL", "(High + Low) / 2"),
  VWAP("VWAP", "VWAP", "Volume Weighted Average Price"),
  EMA_20("EMA 20", "EMA20", "20-period Exponential Moving Avg"),
  EMA_50("EMA 50", "EMA50", "50-period Exponential Moving Avg"),
  EMA_200("EMA 200", "EMA200", "200-period Exponential Moving Avg"),
  RSI_14("RSI (14)", "RSI(14)", "14-period Relative Strength Index", isPointUnit = true),
  HIGH_52W("52W High", "52W High", "52-Week High price"),
  LOW_52W("52W Low", "52W Low", "52-Week Low price"),
  DOWN_52W_HIGH_PCT("H% (Down 52W High)", "H%", "((Close - 52W High) / 52W High) * 100", isPercentageUnit = true),
  UP_52W_LOW_PCT("L% (Up 52W Low)", "L%", "((Close - 52W Low) / 52W Low) * 100", isPercentageUnit = true),
  PRICE_CHANGE_PCT("P% (Day Change)", "P%", "Daily % Price Change", isPercentageUnit = true),
  VOLUME_CHANGE_PCT("V% (Vol Surge)", "V%", "Volume Surge % vs Avg", isPercentageUnit = true);

  companion object {
    val PRICE_COMPARE_ATTRIBUTES = listOf(
      CLOSE, OPEN, HIGH, LOW, PREV_CLOSE, OHLC, HLC, HL, VWAP, EMA_20, EMA_50, EMA_200, HIGH_52W, LOW_52W
    )
  }
}

enum class GrowwComparisonOperator(val symbol: String, val label: String) {
  GT(">", "Greater than (>)"),
  GTE(">=", "Greater or equal (>=)"),
  LT("<", "Less than (<)"),
  LTE("<=", "Less or equal (<=)"),
  EQ("=", "Equals (=)")
}

/**
 * Single Chartink-style indicator condition evaluated against a [GrowwStockItem].
 * Supports both attribute-vs-attribute comparisons (with optional multiplier, e.g. `Close >= 0.98 * 52W High`
 * or `Close > OHLC`) and attribute-vs-constant comparisons (e.g. `RSI(14) > 60` or `H% >= -10`).
 */
data class GrowwIndicatorCondition(
  val id: String,
  val lhs: GrowwIndicatorAttribute,
  val operator: GrowwComparisonOperator,
  val rhsAttribute: GrowwIndicatorAttribute? = null,
  val rhsMultiplier: Double = 1.0,
  val rhsConstantValue: Double? = null
) {
  fun formatClause(): String {
    val lhsName = lhs.shortLabel
    val rhsPart = if (rhsAttribute != null) {
      val multText = if (abs(rhsMultiplier - 1.0) < 0.0005) {
        ""
      } else {
        "${String.format(Locale.US, "%.2f", rhsMultiplier).trimEnd('0').trimEnd('.')} * "
      }
      "$multText${rhsAttribute.shortLabel}"
    } else {
      val c = rhsConstantValue ?: 0.0
      val raw = if (c % 1.0 == 0.0) c.toInt().toString() else String.format(Locale.US, "%.2f", c).trimEnd('0').trimEnd('.')
      if (lhs.isPercentageUnit) "$raw%" else raw
    }
    return "$lhsName ${operator.symbol} $rhsPart"
  }
}

object GrowwIndicatorAttributeUtil {
  private val moshi: Moshi by lazy { Moshi.Builder().build() }
  private val listAdapter by lazy { moshi.adapter(List::class.java) }

  val QUICK_INDICATOR_PRESETS: List<Pair<String, GrowwIndicatorCondition>> = listOf(
    "Close > OHLC" to GrowwIndicatorCondition(
      id = "preset_close_gt_ohlc",
      lhs = GrowwIndicatorAttribute.CLOSE,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.OHLC
    ),
    "Close > HLC" to GrowwIndicatorCondition(
      id = "preset_close_gt_hlc",
      lhs = GrowwIndicatorAttribute.CLOSE,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.HLC
    ),
    "Close > HL" to GrowwIndicatorCondition(
      id = "preset_close_gt_hl",
      lhs = GrowwIndicatorAttribute.CLOSE,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.HL
    ),
    "OHLC > VWAP" to GrowwIndicatorCondition(
      id = "preset_ohlc_gt_vwap",
      lhs = GrowwIndicatorAttribute.OHLC,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.VWAP
    ),
    "HLC > EMA20" to GrowwIndicatorCondition(
      id = "preset_hlc_gt_ema20",
      lhs = GrowwIndicatorAttribute.HLC,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.EMA_20
    ),
    "Close > Open" to GrowwIndicatorCondition(
      id = "preset_close_gt_open",
      lhs = GrowwIndicatorAttribute.CLOSE,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.OPEN
    ),
    "Close > EMA20" to GrowwIndicatorCondition(
      id = "preset_close_gt_ema20",
      lhs = GrowwIndicatorAttribute.CLOSE,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.EMA_20
    ),
    "Close > EMA50" to GrowwIndicatorCondition(
      id = "preset_close_gt_ema50",
      lhs = GrowwIndicatorAttribute.CLOSE,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.EMA_50
    ),
    "Close > EMA200" to GrowwIndicatorCondition(
      id = "preset_close_gt_ema200",
      lhs = GrowwIndicatorAttribute.CLOSE,
      operator = GrowwComparisonOperator.GT,
      rhsAttribute = GrowwIndicatorAttribute.EMA_200
    ),
    "RSI(14) > 60" to GrowwIndicatorCondition(
      id = "preset_rsi_gt_60",
      lhs = GrowwIndicatorAttribute.RSI_14,
      operator = GrowwComparisonOperator.GT,
      rhsConstantValue = 60.0
    ),
    "H% >= -10%" to GrowwIndicatorCondition(
      id = "preset_hpct_gte_neg10",
      lhs = GrowwIndicatorAttribute.DOWN_52W_HIGH_PCT,
      operator = GrowwComparisonOperator.GTE,
      rhsConstantValue = -10.0
    ),
    "L% >= +25%" to GrowwIndicatorCondition(
      id = "preset_lpct_gte_pos25",
      lhs = GrowwIndicatorAttribute.UP_52W_LOW_PCT,
      operator = GrowwComparisonOperator.GTE,
      rhsConstantValue = 25.0
    )
  )

  fun resolveDownFrom52WHighPct(item: GrowwStockItem): Double? {
    return item.downFrom52WHighPct?.takeIf { it.isFinite() }
      ?: FinancialCalculationUtil.calculateDownFrom52WHighPct(item.ltp, item.high52W)
  }

  fun resolveUpFrom52WLowPct(item: GrowwStockItem): Double? {
    return item.upFrom52WLowPct?.takeIf { it.isFinite() }
      ?: FinancialCalculationUtil.calculateUpFrom52WLowPct(item.ltp, item.low52W)
  }

  fun resolveAttributeValue(item: GrowwStockItem, attribute: GrowwIndicatorAttribute): Double? {
    val close = item.ltp.takeIf { it > 0.0 && it.isFinite() }
    val open = item.open.takeIf { it > 0.0 && it.isFinite() }
    val high = item.dayHigh.takeIf { it > 0.0 && it.isFinite() }
    val low = item.dayLow.takeIf { it > 0.0 && it.isFinite() }
    return when (attribute) {
      GrowwIndicatorAttribute.CLOSE -> close
      GrowwIndicatorAttribute.OPEN -> open
      GrowwIndicatorAttribute.HIGH -> high
      GrowwIndicatorAttribute.LOW -> low
      GrowwIndicatorAttribute.PREV_CLOSE -> item.prevClose.takeIf { it > 0.0 && it.isFinite() }
      GrowwIndicatorAttribute.OHLC -> {
        if (open != null && high != null && low != null && close != null) {
          FinancialCalculationUtil.calculateOhlc4(open, high, low, close)
        } else {
          null
        }
      }
      GrowwIndicatorAttribute.HLC -> {
        if (high != null && low != null && close != null) {
          FinancialCalculationUtil.calculateHlc3(high, low, close)
        } else {
          null
        }
      }
      GrowwIndicatorAttribute.HL -> {
        if (high != null && low != null) {
          FinancialCalculationUtil.calculateHl2(high, low)
        } else {
          null
        }
      }
      GrowwIndicatorAttribute.VWAP -> item.vwap?.takeIf { it > 0.0 && it.isFinite() }
      GrowwIndicatorAttribute.EMA_20 -> item.ema20?.takeIf { it > 0.0 && it.isFinite() }
      GrowwIndicatorAttribute.EMA_50 -> item.ema50?.takeIf { it > 0.0 && it.isFinite() }
      GrowwIndicatorAttribute.EMA_200 -> item.ema200?.takeIf { it > 0.0 && it.isFinite() }
      GrowwIndicatorAttribute.RSI_14 -> item.rsi?.takeIf { it.isFinite() && it > 0.0 }
      GrowwIndicatorAttribute.HIGH_52W -> item.high52W.takeIf { it > 0.0 && it.isFinite() }
      GrowwIndicatorAttribute.LOW_52W -> item.low52W.takeIf { it > 0.0 && it.isFinite() }
      GrowwIndicatorAttribute.DOWN_52W_HIGH_PCT -> resolveDownFrom52WHighPct(item)
      GrowwIndicatorAttribute.UP_52W_LOW_PCT -> resolveUpFrom52WLowPct(item)
      GrowwIndicatorAttribute.PRICE_CHANGE_PCT -> item.priceChangePercent.takeIf { it.isFinite() }
      GrowwIndicatorAttribute.VOLUME_CHANGE_PCT -> item.volumeChangePercent.takeIf { it.isFinite() }
    }
  }

  fun evaluateCondition(item: GrowwStockItem, condition: GrowwIndicatorCondition): Boolean {
    val lhsVal = resolveAttributeValue(item, condition.lhs) ?: return false
    val rhsVal = if (condition.rhsAttribute != null) {
      val attrVal = resolveAttributeValue(item, condition.rhsAttribute) ?: return false
      attrVal * condition.rhsMultiplier
    } else {
      condition.rhsConstantValue ?: return false
    }
    if (!lhsVal.isFinite() || !rhsVal.isFinite()) return false
    return when (condition.operator) {
      GrowwComparisonOperator.GT -> lhsVal > rhsVal
      GrowwComparisonOperator.GTE -> lhsVal >= rhsVal
      GrowwComparisonOperator.LT -> lhsVal < rhsVal
      GrowwComparisonOperator.LTE -> lhsVal <= rhsVal
      GrowwComparisonOperator.EQ -> abs(lhsVal - rhsVal) <= 0.01
    }
  }

  fun encodeConditions(conditions: List<GrowwIndicatorCondition>): String {
    if (conditions.isEmpty()) return "[]"
    val raw = conditions.map { c ->
      buildMap<String, Any> {
        put("id", c.id)
        put("lhs", c.lhs.name)
        put("op", c.operator.name)
        c.rhsAttribute?.let { put("rhsAttr", it.name) }
        put("mult", c.rhsMultiplier)
        c.rhsConstantValue?.let { put("rhsConst", it) }
      }
    }
    return listAdapter.toJson(raw)
  }

  @Suppress("UNCHECKED_CAST")
  fun decodeConditionsList(rawList: List<*>?): List<GrowwIndicatorCondition> {
    if (rawList.isNullOrEmpty()) return emptyList()
    return rawList.mapNotNull { entry ->
      val m = entry as? Map<String, Any?> ?: return@mapNotNull null
      val id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
      val lhsStr = (m["lhs"] as? String) ?: return@mapNotNull null
      val opStr = (m["op"] as? String) ?: return@mapNotNull null
      val lhs = try { GrowwIndicatorAttribute.valueOf(lhsStr) } catch (_: Exception) { return@mapNotNull null }
      val op = try { GrowwComparisonOperator.valueOf(opStr) } catch (_: Exception) { return@mapNotNull null }
      val rhsAttrStr = m["rhsAttr"] as? String
      val rhsAttr = rhsAttrStr?.let {
        try { GrowwIndicatorAttribute.valueOf(it) } catch (_: Exception) { null }
      }
      val mult = (m["mult"] as? Number)?.toDouble() ?: 1.0
      val rhsConst = (m["rhsConst"] as? Number)?.toDouble()
      if (rhsAttr == null && rhsConst == null) return@mapNotNull null
      GrowwIndicatorCondition(
        id = id,
        lhs = lhs,
        operator = op,
        rhsAttribute = rhsAttr,
        rhsMultiplier = mult,
        rhsConstantValue = rhsConst
      )
    }
  }

  fun decodeConditions(jsonStr: String?): List<GrowwIndicatorCondition> {
    if (jsonStr.isNullOrBlank() || jsonStr == "[]") return emptyList()
    return try {
      val rawList = listAdapter.fromJson(jsonStr) as? List<*>
      decodeConditionsList(rawList)
    } catch (_: Exception) {
      emptyList()
    }
  }
}
