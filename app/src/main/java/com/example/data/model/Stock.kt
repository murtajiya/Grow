package com.example.data.model

data class Stock(
  val symbol: String,
  val name: String,
  val exchange: String = "NSE",
  val price: Double,
  val change: Double,
  val changePercent: Double,
  val volume: Long,
  val avgVolume: Long,
  val rVol: Double, // Relative volume e.g. 2.8x
  val high52W: Double,
  val low52W: Double,
  val dayHigh: Double,
  val dayLow: Double,
  val open: Double,
  val prevClose: Double,
  val sector: String,
  val marketCapCategory: String, // Large Cap, Mid Cap, Small Cap
  val rsi: Double,
  val macdSignal: String, // "Bullish Crossover", "Rising", "Bearish Crossover"
  val ema20: Double,
  val ema50: Double,
  val ema200: Double,
  val vwap: Double,
  val supertrendSignal: String, // "BUY", "SELL"
  val technicalRating: String, // "Strong Buy", "Buy", "Neutral", "Sell"
  val triggeredCondition: String, // The exact scan rule met
  val deliveryPercent: Double = 54.2,
  val isStarred: Boolean = false,
  val fundamentals: FundamentalData? = null,
  val extraIndicators: Map<String, String> = emptyMap(),
  val dataTimestampMillis: Long = System.currentTimeMillis(),
  val isRealtimeAuthorized: Boolean = true
) {
  fun getTimeframeTechnicalRating(tf: String): TimeframeTechnicalRating {
    val candles = com.example.data.network.TechnicalAnalysisEngine.deriveTimeframeCandles(tf, this, emptyList())
    return com.example.data.network.TechnicalAnalysisEngine.evaluateTimeframeTechnicalScore(tf, this, candles).rating
  }
}
