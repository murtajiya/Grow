package com.example.data.model

data class Scanner(
  val id: String,
  val title: String,
  val description: String,
  val chartinkQuery: String,
  val category: String, // "Breakout", "Intraday", "Momentum", "Reversal", "Swing", "Bearish"
  val timeframe: String, // "15 min", "Daily", "5 min", "Hourly"
  val sentiment: String, // "BULLISH", "BEARISH", "NEUTRAL"
  val stockSymbols: List<String>,
  val isDefault: Boolean = false,
  val matchAll: Boolean = true,
  val optionalColumns: List<String> = emptyList(),
  val isCustomized: Boolean = false
)

data class ScannerCustomVersion(
  val versionId: String,
  val scannerId: String,
  val versionName: String,
  val title: String,
  val description: String,
  val chartinkQuery: String,
  val category: String,
  val timeframe: String,
  val sentiment: String,
  val matchAll: Boolean = true,
  val optionalColumns: List<String> = emptyList(),
  val savedAtMillis: Long = System.currentTimeMillis()
)

object AtlasOptionalColumns {
  const val LTP = "LTP"
  const val RSI = "RSI"
  const val VWAP = "VWAP"
  const val RVOL = "RVOL"
  const val OHLC = "OHLC"

  val ALL_OPTIONAL: List<Pair<String, String>> = listOf(
    LTP to "LTP (₹)",
    RSI to "RSI(14)",
    VWAP to "VWAP",
    RVOL to "RVol",
    OHLC to "OHLC Avg"
  )
}
