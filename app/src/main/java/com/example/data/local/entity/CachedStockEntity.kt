package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.FundamentalData
import com.example.data.model.Stock
import org.json.JSONObject

@Entity(tableName = "cached_stocks")
data class CachedStockEntity(
  @PrimaryKey val symbol: String,
  val name: String,
  val exchange: String = "NSE",
  val price: Double,
  val change: Double,
  val changePercent: Double,
  val volume: Long,
  val avgVolume: Long,
  val rVol: Double,
  val high52W: Double,
  val low52W: Double,
  val dayHigh: Double,
  val dayLow: Double,
  val open: Double,
  val prevClose: Double,
  val sector: String,
  val marketCapCategory: String,
  val rsi: Double,
  val macdSignal: String,
  val ema20: Double,
  val ema50: Double,
  val ema200: Double,
  val vwap: Double,
  val supertrendSignal: String,
  val technicalRating: String,
  val triggeredCondition: String,
  val deliveryPercent: Double = 54.2,
  val isStarred: Boolean = false,
  val extraIndicatorsJson: String = "{}",
  val dataTimestampMillis: Long = System.currentTimeMillis(),
  val isRealtimeAuthorized: Boolean = true,
  val cachedAtMillis: Long = System.currentTimeMillis()
) {
  fun toDomain(): Stock {
    val extraMap = try {
      val json = JSONObject(extraIndicatorsJson)
      val map = mutableMapOf<String, String>()
      val keys = json.keys()
      if (keys != null) {
        while (keys.hasNext()) {
          val k = keys.next()
          map[k] = json.optString(k, "")
        }
      }
      if (map.isNotEmpty()) map else parseSimpleJsonMap(extraIndicatorsJson)
    } catch (_: Exception) {
      parseSimpleJsonMap(extraIndicatorsJson)
    }

    return Stock(
      symbol = symbol,
      name = name,
      exchange = exchange,
      price = price,
      change = change,
      changePercent = changePercent,
      volume = volume,
      avgVolume = avgVolume,
      rVol = rVol,
      high52W = high52W,
      low52W = low52W,
      dayHigh = dayHigh,
      dayLow = dayLow,
      open = open,
      prevClose = prevClose,
      sector = sector,
      marketCapCategory = marketCapCategory,
      rsi = rsi,
      macdSignal = macdSignal,
      ema20 = ema20,
      ema50 = ema50,
      ema200 = ema200,
      vwap = vwap,
      supertrendSignal = supertrendSignal,
      technicalRating = technicalRating,
      triggeredCondition = triggeredCondition,
      deliveryPercent = deliveryPercent,
      isStarred = isStarred,
      fundamentals = null,
      extraIndicators = extraMap,
      dataTimestampMillis = dataTimestampMillis,
      isRealtimeAuthorized = isRealtimeAuthorized
    )
  }

  companion object {
    private fun parseSimpleJsonMap(raw: String): Map<String, String> {
      val trimmed = raw.trim().removeSurrounding("{", "}")
      if (trimmed.isBlank()) return emptyMap()
      val result = mutableMapOf<String, String>()
      trimmed.split(",").forEach { pair ->
        val parts = pair.split(":", limit = 2)
        if (parts.size == 2) {
          val k = parts[0].trim().removeSurrounding("\"")
          val v = parts[1].trim().removeSurrounding("\"")
          if (k.isNotBlank()) result[k] = v
        }
      }
      return result
    }

    fun fromDomain(stock: Stock, cachedAt: Long = System.currentTimeMillis()): CachedStockEntity {
      val extraJson = try {
        val obj = JSONObject()
        stock.extraIndicators.forEach { (k, v) -> obj.put(k, v) }
        val str = obj.toString()
        if (!str.isNullOrBlank() && str != "{}") {
          str
        } else {
          stock.extraIndicators.entries.joinToString(",", "{", "}") { "\"${it.key}\":\"${it.value}\"" }
        }
      } catch (_: Exception) {
        stock.extraIndicators.entries.joinToString(",", "{", "}") { "\"${it.key}\":\"${it.value}\"" }
      }

      return CachedStockEntity(
        symbol = stock.symbol,
        name = stock.name,
        exchange = stock.exchange,
        price = stock.price,
        change = stock.change,
        changePercent = stock.changePercent,
        volume = stock.volume,
        avgVolume = stock.avgVolume,
        rVol = stock.rVol,
        high52W = stock.high52W,
        low52W = stock.low52W,
        dayHigh = stock.dayHigh,
        dayLow = stock.dayLow,
        open = stock.open,
        prevClose = stock.prevClose,
        sector = stock.sector,
        marketCapCategory = stock.marketCapCategory,
        rsi = stock.rsi,
        macdSignal = stock.macdSignal,
        ema20 = stock.ema20,
        ema50 = stock.ema50,
        ema200 = stock.ema200,
        vwap = stock.vwap,
        supertrendSignal = stock.supertrendSignal,
        technicalRating = stock.technicalRating,
        triggeredCondition = stock.triggeredCondition,
        deliveryPercent = stock.deliveryPercent,
        isStarred = stock.isStarred,
        extraIndicatorsJson = extraJson,
        dataTimestampMillis = stock.dataTimestampMillis,
        isRealtimeAuthorized = stock.isRealtimeAuthorized,
        cachedAtMillis = cachedAt
      )
    }
  }
}
