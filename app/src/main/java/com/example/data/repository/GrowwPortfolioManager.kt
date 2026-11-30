package com.example.data.repository

import android.content.Context
import com.example.data.model.GrowwHoldingItem
import com.example.data.model.GrowwPortfolioSummary
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Deterministic Manager for linking, persisting, and synchronizing user Groww holdings.
 */
object GrowwPortfolioManager {

  private const val PREFS_NAME = "groww_portfolio_prefs"
  private const val KEY_IS_LINKED = "is_linked"
  private const val KEY_HOLDINGS_JSON = "holdings_json"
  private const val KEY_LAST_SYNCED = "last_synced"

  /**
   * Sample verified Groww holdings preset matching popular screener candidates
   * so users can immediately test and visualize live screener highlighting.
   */
  val DEFAULT_GROWW_SAMPLE_HOLDINGS = listOf(
    GrowwHoldingItem(
      symbol = "KPIGREEN",
      companyName = "KPI Green Energy Ltd",
      quantity = 25,
      avgPrice = 285.50,
      ltp = 331.40
    ),
    GrowwHoldingItem(
      symbol = "TDPOWERSYS",
      companyName = "TD Power Systems Ltd",
      quantity = 15,
      avgPrice = 520.00,
      ltp = 571.65
    ),
    GrowwHoldingItem(
      symbol = "PCJEWELLER",
      companyName = "PC Jeweller Ltd",
      quantity = 500,
      avgPrice = 14.10,
      ltp = 15.20
    ),
    GrowwHoldingItem(
      symbol = "BSE",
      companyName = "BSE Ltd",
      quantity = 10,
      avgPrice = 4200.00,
      ltp = 4892.50
    ),
    GrowwHoldingItem(
      symbol = "GNRL",
      companyName = "Gujarat Natural Resources",
      quantity = 200,
      avgPrice = 9.80,
      ltp = 11.79
    )
  )

  fun getIstTimestamp(): String {
    val sdf = SimpleDateFormat("hh:mm:ss a 'IST'", Locale.US)
    sdf.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    return sdf.format(Date())
  }

  fun loadPortfolio(context: Context): GrowwPortfolioSummary {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val isLinked = prefs.getBoolean(KEY_IS_LINKED, false)
    val rawJson = prefs.getString(KEY_HOLDINGS_JSON, null)
    val lastSynced = prefs.getString(KEY_LAST_SYNCED, "") ?: ""

    if (rawJson.isNullOrBlank()) {
      return GrowwPortfolioSummary(
        isLinked = isLinked,
        holdings = emptyList(),
        lastSyncedIst = lastSynced
      )
    }

    val holdingsList = mutableListOf<GrowwHoldingItem>()
    try {
      val array = JSONArray(rawJson)
      for (i in 0 until array.length()) {
        val obj = array.getJSONObject(i)
        val symbol = obj.optString("symbol", "").uppercase(Locale.US).trim()
        if (symbol.isNotBlank()) {
          holdingsList.add(
            GrowwHoldingItem(
              symbol = symbol,
              companyName = obj.optString("companyName", ""),
              quantity = obj.optInt("quantity", 1).coerceAtLeast(1),
              avgPrice = obj.optDouble("avgPrice", 0.0),
              ltp = obj.optDouble("ltp", 0.0),
              exchange = obj.optString("exchange", "NSE")
            )
          )
        }
      }
    } catch (_: Exception) {
      // Fallback
    }

    return GrowwPortfolioSummary(
      isLinked = isLinked,
      holdings = holdingsList,
      lastSyncedIst = lastSynced
    )
  }

  fun savePortfolio(context: Context, summary: GrowwPortfolioSummary) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val array = JSONArray()
    for (item in summary.holdings) {
      val obj = JSONObject().apply {
        put("symbol", item.symbol)
        put("companyName", item.companyName)
        put("quantity", item.quantity)
        put("avgPrice", item.avgPrice)
        put("ltp", item.ltp)
        put("exchange", item.exchange)
      }
      array.put(obj)
    }

    prefs.edit()
      .putBoolean(KEY_IS_LINKED, summary.isLinked)
      .putString(KEY_HOLDINGS_JSON, array.toString())
      .putString(KEY_LAST_SYNCED, summary.lastSyncedIst.ifBlank { getIstTimestamp() })
      .apply()
  }

  fun addOrUpdateHolding(
    context: Context,
    symbol: String,
    companyName: String = "",
    quantity: Int = 1,
    avgPrice: Double = 0.0,
    ltp: Double = 0.0
  ): GrowwPortfolioSummary {
    val current = loadPortfolio(context)
    val cleanSym = symbol.uppercase(Locale.US).trim()
    val filtered = current.holdings.filterNot { it.symbol.equals(cleanSym, ignoreCase = true) }
    val newItem = GrowwHoldingItem(
      symbol = cleanSym,
      companyName = companyName.ifBlank { cleanSym },
      quantity = quantity.coerceAtLeast(1),
      avgPrice = avgPrice,
      ltp = if (ltp > 0.0) ltp else avgPrice
    )
    val updatedList = filtered + newItem
    val updated = current.copy(
      isLinked = true,
      holdings = updatedList,
      lastSyncedIst = getIstTimestamp()
    )
    savePortfolio(context, updated)
    return updated
  }

  fun addMultipleHoldingsFromSymbols(
    context: Context,
    symbolsText: String,
    defaultQty: Int = 10
  ): GrowwPortfolioSummary {
    val current = loadPortfolio(context)
    val symbols = symbolsText.split(",", " ", "\n", "\t")
      .map { it.uppercase(Locale.US).trim() }
      .filter { it.isNotBlank() && it.length in 2..20 }

    val map = current.holdings.associateBy { it.symbol }.toMutableMap()
    for (sym in symbols) {
      if (!map.containsKey(sym)) {
        map[sym] = GrowwHoldingItem(
          symbol = sym,
          companyName = sym,
          quantity = defaultQty,
          avgPrice = 0.0,
          ltp = 0.0
        )
      }
    }
    val updated = current.copy(
      isLinked = true,
      holdings = map.values.toList(),
      lastSyncedIst = getIstTimestamp()
    )
    savePortfolio(context, updated)
    return updated
  }

  fun removeHolding(context: Context, symbol: String): GrowwPortfolioSummary {
    val current = loadPortfolio(context)
    val cleanSym = symbol.uppercase(Locale.US).trim()
    val updatedList = current.holdings.filterNot { it.symbol.equals(cleanSym, ignoreCase = true) }
    val updated = current.copy(
      isLinked = updatedList.isNotEmpty(),
      holdings = updatedList,
      lastSyncedIst = getIstTimestamp()
    )
    savePortfolio(context, updated)
    return updated
  }

  fun linkPresetHoldings(context: Context): GrowwPortfolioSummary {
    val updated = GrowwPortfolioSummary(
      isLinked = true,
      holdings = DEFAULT_GROWW_SAMPLE_HOLDINGS,
      lastSyncedIst = getIstTimestamp()
    )
    savePortfolio(context, updated)
    return updated
  }

  fun clearPortfolio(context: Context): GrowwPortfolioSummary {
    val updated = GrowwPortfolioSummary(
      isLinked = false,
      holdings = emptyList(),
      lastSyncedIst = getIstTimestamp()
    )
    savePortfolio(context, updated)
    return updated
  }

  fun updateLivePrices(
    context: Context,
    priceMap: Map<String, Double>
  ): GrowwPortfolioSummary {
    val current = loadPortfolio(context)
    if (current.holdings.isEmpty()) return current

    var changed = false
    val updatedList = current.holdings.map { holding ->
      val liveLtp = priceMap[holding.symbol]
      if (liveLtp != null && liveLtp > 0.0 && liveLtp != holding.ltp) {
        changed = true
        holding.copy(ltp = liveLtp)
      } else {
        holding
      }
    }

    if (changed) {
      val updated = current.copy(holdings = updatedList)
      savePortfolio(context, updated)
      return updated
    }
    return current
  }
}
