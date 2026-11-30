package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.Scanner
import org.json.JSONArray

@Entity(tableName = "cached_scanners")
data class CachedScannerEntity(
  @PrimaryKey val id: String,
  val dashboardId: String,
  val title: String,
  val description: String,
  val chartinkQuery: String,
  val category: String,
  val timeframe: String,
  val sentiment: String,
  val stockSymbolsJson: String = "[]",
  val cachedAtMillis: Long = System.currentTimeMillis()
) {
  fun toDomain(): Scanner {
    val symbolsList = try {
      val arr = JSONArray(stockSymbolsJson)
      if (arr.length() > 0) {
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
          val s = arr.optString(i, "").trim().uppercase()
          if (s.isNotBlank()) list.add(s)
        }
        list
      } else {
        stockSymbolsJson.removeSurrounding("[", "]")
          .split(",")
          .map { it.trim().removeSurrounding("\"").uppercase() }
          .filter { it.isNotBlank() }
      }
    } catch (_: Exception) {
      stockSymbolsJson.removeSurrounding("[", "]")
        .split(",")
        .map { it.trim().removeSurrounding("\"").uppercase() }
        .filter { it.isNotBlank() }
    }

    return Scanner(
      id = id,
      title = title,
      description = description,
      chartinkQuery = chartinkQuery,
      category = category,
      timeframe = timeframe,
      sentiment = sentiment,
      stockSymbols = symbolsList
    )
  }

  companion object {
    fun fromDomain(scanner: Scanner, dashboardId: String, cachedAt: Long = System.currentTimeMillis()): CachedScannerEntity {
      val symbolsJson = try {
        val arr = JSONArray()
        scanner.stockSymbols.forEach { arr.put(it) }
        val str = arr.toString()
        if (!str.isNullOrBlank() && str != "[]") str else scanner.stockSymbols.joinToString(",", "[", "]") { "\"$it\"" }
      } catch (_: Exception) {
        scanner.stockSymbols.joinToString(",", "[", "]") { "\"$it\"" }
      }

      return CachedScannerEntity(
        id = scanner.id,
        dashboardId = dashboardId,
        title = scanner.title,
        description = scanner.description,
        chartinkQuery = scanner.chartinkQuery,
        category = scanner.category,
        timeframe = scanner.timeframe,
        sentiment = scanner.sentiment,
        stockSymbolsJson = symbolsJson,
        cachedAtMillis = cachedAt
      )
    }
  }
}
