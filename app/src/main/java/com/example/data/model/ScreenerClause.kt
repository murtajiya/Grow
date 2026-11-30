package com.example.data.model

data class ScreenerClause(
  val id: String,
  val timeframe: String = "5 minute", // "Latest", "1 minute", "2 minute", "3 minute", "5 minute", "15 minute", "Hourly", "Daily", "Weekly"
  val offset: String = "[0]", // "[0]", "[-1]", "[-2]"
  val indicator: String = "RSI(14)", // "Close", "Volume", "RSI(14)", "EMA(20)", "EMA(50)", "VWAP", "Supertrend(10,3)", "ADX(14)", "Change %", "RVol"
  val operator: String = ">", // ">", "<", ">=", "<=", "crossed above", "crossed below"
  val compareToType: String = "VALUE", // "VALUE" or "INDICATOR"
  val value: Double = 60.0,
  val compareIndicator: String = "VWAP",
  val multiplier: Double = 1.0
) {
  fun toChartinkSyntax(): String {
    val tfPrefix = if (timeframe.equals("Latest", ignoreCase = true)) "latest" else "$offset ${timeframe.lowercase()}"
    val lhs = when (indicator) {
      "RSI(14)" -> "$tfPrefix rsi( 14 )"
      "EMA(20)" -> "$tfPrefix ema( close , 20 )"
      "EMA(50)" -> "$tfPrefix ema( close , 50 )"
      "EMA(200)" -> "$tfPrefix ema( close , 200 )"
      "SMA(20)" -> "$tfPrefix sma( close , 20 )"
      "VWAP" -> "$tfPrefix vwap"
      "Supertrend(10,3)" -> "$tfPrefix supertrend( 10 , 3 )"
      "ADX(14)" -> "$tfPrefix adx( 14 )"
      "Upper Bollinger(20,2)" -> "$tfPrefix upper bollinger band( 20 , 2 )"
      "Volume" -> "$tfPrefix volume"
      "Close" -> "$tfPrefix close"
      "High" -> "$tfPrefix high"
      "Low" -> "$tfPrefix low"
      "Open" -> "$tfPrefix open"
      "OHLC" -> "( $tfPrefix open + $tfPrefix high + $tfPrefix low + $tfPrefix close ) / 4"
      "HLC" -> "( $tfPrefix high + $tfPrefix low + $tfPrefix close ) / 3"
      "HL" -> "( $tfPrefix high + $tfPrefix low ) / 2"
      "RVol" -> "rvol"
      "Change %" -> "per_chg"
      "FS (16-Pt)" -> "fs_score"
      "TS (Rating)" -> "ts_rating"
      else -> "$tfPrefix ${indicator.lowercase()}"
    }

    val rhs = if (compareToType == "INDICATOR") {
      val baseRhs = when (compareIndicator) {
        "VWAP" -> "$tfPrefix vwap"
        "EMA(20)" -> "$tfPrefix ema( close , 20 )"
        "EMA(50)" -> "$tfPrefix ema( close , 50 )"
        "EMA(200)" -> "$tfPrefix ema( close , 200 )"
        "Supertrend(10,3)" -> "$tfPrefix supertrend( 10 , 3 )"
        "SMA(Volume,20)" -> "$tfPrefix sma( volume , 20 )"
        "Prev High [-1]" -> "[-1] ${timeframe.lowercase()} high"
        "Prev Low [-1]" -> "[-1] ${timeframe.lowercase()} low"
        "Upper Bollinger(20,2)" -> "$tfPrefix upper bollinger band( 20 , 2 )"
        else -> "$tfPrefix ${compareIndicator.lowercase()}"
      }
      if (multiplier != 1.0) "$baseRhs * $multiplier" else baseRhs
    } else {
      if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
    }

    return "$lhs $operator $rhs"
  }
}

data class SavedScreener(
  val id: String,
  val name: String,
  val segment: String, // "Cash", "F&O", "Nifty 500", "Nifty 50", "Bank Nifty"
  val matchAll: Boolean, // true = ALL (AND), false = ANY (OR)
  val clauses: List<ScreenerClause>,
  val rawQueryOverride: String? = null,
  val isProRealtime: Boolean = true,
  val isDefault: Boolean = false
) {
  fun buildFullChartinkQuery(): String {
    if (!rawQueryOverride.isNullOrBlank()) return rawQueryOverride
    val segCode = when (segment) {
      "F&O" -> "33489"
      "Nifty 500" -> "33492"
      "Nifty 50" -> "33490"
      else -> "cash"
    }
    val joiner = if (matchAll) " and " else " or "
    val body = clauses.joinToString(joiner) { it.toChartinkSyntax() }
    return "( {$segCode} ( $body ) )"
  }
}

data class WatchlistGroup(
  val id: String,
  val name: String,
  val symbols: List<String>
)
