package com.example.data.model

data class Candle(
  val timeLabel: String,
  val open: Double,
  val high: Double,
  val low: Double,
  val close: Double,
  val volume: Long,
  val ema20: Double = 0.0,
  val ema50: Double = 0.0,
  val ema200: Double = 0.0,
  val vwap: Double = 0.0,
  val supertrend: Double = 0.0,
  val isSupertrendBullish: Boolean = true,
  val rsi: Double = 50.0
) {
  val isBullish: Boolean get() = close >= open
}
