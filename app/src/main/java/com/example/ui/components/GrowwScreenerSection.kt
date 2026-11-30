package com.example.ui.components

import androidx.compose.ui.graphics.Color
import com.example.data.network.GrowwStockItem
import com.example.util.GrowwIndicatorAttributeUtil
import com.example.util.GrowwIndicatorCondition
import com.squareup.moshi.Moshi

/**
 * Cohesive Theme configuration for Lite Dark and Light modes.
 */
data class GrowwThemeColors(
  val isDark: Boolean,
  val background: Color,
  val cardBackground: Color,
  val cardHeaderBackground: Color,
  val surfaceBorder: Color,
  val textPrimary: Color,
  val textSecondary: Color,
  val textMuted: Color,
  val pillBackground: Color,
  val pillBorder: Color,
  val chipBackground: Color,
  val chipBorder: Color,
  val greenPositive: Color = Color(0xFF10B981),
  val redNegative: Color = Color(0xFFEF4444),
  val mintGreen: Color = Color(0xFF00D09C),
  val amberWarning: Color = Color(0xFFF59E0B),
  val cyanAccent: Color = Color(0xFF06B6D4),
  val purpleAccent: Color = Color(0xFFA855F7)
) {
  companion object {
    fun liteDark(): GrowwThemeColors = GrowwThemeColors(
      isDark = true,
      background = Color(0xFF0F172A),
      cardBackground = Color(0xFF1A2233),
      cardHeaderBackground = Color(0xFF141C2E),
      surfaceBorder = Color(0xFF334155),
      textPrimary = Color(0xFFE5E7EB),
      textSecondary = Color(0xFF94A3B8),
      textMuted = Color(0xFF64748B),
      pillBackground = Color(0xFF1E293B),
      pillBorder = Color(0xFF334155),
      chipBackground = Color(0xFF1E293B),
      chipBorder = Color(0xFF334155)
    )

    fun light(): GrowwThemeColors = GrowwThemeColors(
      isDark = false,
      background = Color(0xFFF8FAFC),
      cardBackground = Color(0xFFFFFFFF),
      cardHeaderBackground = Color(0xFFF1F5F9),
      surfaceBorder = Color(0xFFE2E8F0),
      textPrimary = Color(0xFF111827),
      textSecondary = Color(0xFF475569),
      textMuted = Color(0xFF94A3B8),
      pillBackground = Color(0xFFEDF2F7),
      pillBorder = Color(0xFFCBD5E1),
      chipBackground = Color(0xFFF1F5F9),
      chipBorder = Color(0xFFCBD5E1)
    )
  }
}

/**
 * Filter match evaluation mode:
 * - MATCH_ALL: Every active condition category must be met (AND logic).
 * - MATCH_ANY: At least one active condition category must be met (OR logic).
 * - AT_LEAST_N: At least N active condition categories must be met (e.g. 2 of 3).
 */
enum class GrowwMatchMode {
  MATCH_ALL,
  MATCH_ANY,
  AT_LEAST_N
}

/**
 * Filter configuration models for Groww Screener evaluation & serialization.
 */
data class GrowwFilterState(
  val matchMode: GrowwMatchMode = GrowwMatchMode.MATCH_ALL,
  val matchMinCount: Int = 2,
  val selectedMcaps: Set<Double> = setOf(1000.0),
  val selectedVols: Set<Double> = setOf(50.0),
  val selectedPriceRanges: Set<String> = emptySet(),
  val selectedRatings: Set<String> = emptySet(),
  val selectedFundamentalRatings: Set<String> = emptySet(),
  val selectedSectors: Set<String> = emptySet(),
  val indicatorConditions: List<GrowwIndicatorCondition> = emptyList()
)

data class GrowwSavedFilterPreset(
  val id: String,
  val name: String,
  val filter: GrowwFilterState,
  val createdAtMs: Long = System.currentTimeMillis()
)

private val growwFilterMoshi: Moshi by lazy { Moshi.Builder().build() }
private val growwFilterListAdapter by lazy { growwFilterMoshi.adapter(List::class.java) }

fun encodeGrowwSavedFilterPresets(presets: List<GrowwSavedFilterPreset>): String {
  if (presets.isEmpty()) return "[]"
  val raw = presets.map { preset ->
    mapOf(
      "id" to preset.id,
      "name" to preset.name,
      "createdAtMs" to preset.createdAtMs,
      "matchMode" to preset.filter.matchMode.name,
      "matchMinCount" to preset.filter.matchMinCount,
      "selectedMcaps" to preset.filter.selectedMcaps.toList(),
      "selectedVols" to preset.filter.selectedVols.toList(),
      "selectedPriceRanges" to preset.filter.selectedPriceRanges.toList(),
      "selectedRatings" to preset.filter.selectedRatings.toList(),
      "selectedFundamentalRatings" to preset.filter.selectedFundamentalRatings.toList(),
      "selectedSectors" to preset.filter.selectedSectors.toList(),
      "indicatorConditionsJson" to GrowwIndicatorAttributeUtil.encodeConditions(preset.filter.indicatorConditions)
    )
  }
  return growwFilterListAdapter.toJson(raw)
}

@Suppress("UNCHECKED_CAST")
fun decodeGrowwSavedFilterPresets(jsonStr: String): List<GrowwSavedFilterPreset> {
  if (jsonStr.isBlank() || jsonStr == "[]") return emptyList()
  return try {
    val rawList = growwFilterListAdapter.fromJson(jsonStr) as? List<Map<String, Any>> ?: return emptyList()
    rawList.mapNotNull { m ->
      val id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
      val name = (m["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
      val createdAt = (m["createdAtMs"] as? Number)?.toLong() ?: 0L
      val modeStr = (m["matchMode"] as? String) ?: "MATCH_ALL"
      val mode = try { GrowwMatchMode.valueOf(modeStr) } catch (_: Exception) { GrowwMatchMode.MATCH_ALL }
      val minCount = (m["matchMinCount"] as? Number)?.toInt() ?: 2
      val mcaps = (m["selectedMcaps"] as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() }?.toSet() ?: emptySet()
      val vols = (m["selectedVols"] as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() }?.toSet() ?: emptySet()
      val prices = (m["selectedPriceRanges"] as? List<*>)?.mapNotNull { it as? String }?.toSet() ?: emptySet()
      val ratings = (m["selectedRatings"] as? List<*>)?.mapNotNull { it as? String }?.toSet() ?: emptySet()
      val fsRatings = (m["selectedFundamentalRatings"] as? List<*>)?.mapNotNull { it as? String }?.toSet() ?: emptySet()
      val sectors = (m["selectedSectors"] as? List<*>)?.mapNotNull { it as? String }?.toSet() ?: emptySet()
      val indConditions = GrowwIndicatorAttributeUtil.decodeConditions(m["indicatorConditionsJson"] as? String)

      GrowwSavedFilterPreset(
        id = id,
        name = name,
        filter = GrowwFilterState(
          matchMode = mode,
          matchMinCount = minCount,
          selectedMcaps = mcaps,
          selectedVols = vols,
          selectedPriceRanges = prices,
          selectedRatings = ratings,
          selectedFundamentalRatings = fsRatings,
          selectedSectors = sectors,
          indicatorConditions = indConditions
        ),
        createdAtMs = createdAt
      )
    }
  } catch (_: Exception) {
    emptyList()
  }
}

fun buildDefaultPresetName(filter: GrowwFilterState, existingCount: Int): String {
  val parts = mutableListOf<String>()
  if (filter.selectedRatings.isNotEmpty()) {
    parts.add(filter.selectedRatings.joinToString("/") { it.replace("_", " ") })
  }
  if (filter.selectedFundamentalRatings.isNotEmpty()) {
    parts.add("FS:" + filter.selectedFundamentalRatings.joinToString("/") { it.replace("_", " ") })
  }
  if (filter.indicatorConditions.isNotEmpty()) {
    parts.add(filter.indicatorConditions.first().formatClause())
  }
  if (filter.selectedVols.isNotEmpty() && !filter.selectedVols.contains(0.0)) {
    parts.add("Vol>${filter.selectedVols.minOrNull()?.toInt() ?: 50}%")
  }
  return if (parts.isNotEmpty()) parts.take(2).joinToString(" & ").take(28) else "Filter #${existingCount + 1}"
}

fun lookupSector(symbol: String): String {
  return when (symbol.uppercase()) {
    "HDFCBANK", "ICICIBANK", "SBIN", "BAJFINANCE", "JIOFIN", "IRFC", "PFC", "RECLTD", "REPCOHOME", "MONEYVIEW", "BSE", "CDSL", "MCX", "ANGELONE" -> "Banking & Fin"
    "TCS", "INFY", "KPITTECH", "PERSISTENT", "COFORGE", "NETWEB", "GROWW" -> "Tech & IT"
    "RELIANCE", "KPIGREEN", "KPEL", "IREDA", "NTPC", "POWERGRID", "ONGC", "SUZLON", "AEGISLOG" -> "Energy & Power"
    "SUNPHARMA", "AARTIDRUGS", "SAILIFE", "DIVISLAB", "GLAXO", "ALEMBICLTD", "ENTERO", "SPARC" -> "Pharma & Health"
    "TATAMOTORS", "M&M", "RRKABEL", "FINCABLES", "TDPOWERSYS" -> "Auto & Ancillary"
    "TRENT", "ZOMATO", "V2RETAIL", "PCJEWELLER", "BLSPOLY" -> "Consumer & Retail"
    "TATASTEEL", "HINDALCO", "VEDL", "COALINDIA" -> "Metals & Mining"
    "LT", "BEL", "HAL", "DIXON", "POLYCAB", "RVNL", "MAZDOCK", "QUESS", "KANOHAR", "CHEMPLASTS", "TONBO", "DATAPATTNS", "GNRL" -> "Infra & Capital"
    else -> "Diversified"
  }
}

fun countActiveConditions(filter: GrowwFilterState): Int {
  var count = 0
  if (filter.selectedMcaps.isNotEmpty() && !filter.selectedMcaps.contains(0.0)) count++
  if (filter.selectedVols.isNotEmpty() && !filter.selectedVols.contains(0.0)) count++
  if (filter.selectedPriceRanges.isNotEmpty() && !filter.selectedPriceRanges.contains("ALL")) count++
  if (filter.selectedRatings.isNotEmpty() && !filter.selectedRatings.contains("ALL")) count++
  if (filter.selectedFundamentalRatings.isNotEmpty() && !filter.selectedFundamentalRatings.contains("ALL")) count++
  if (filter.selectedSectors.isNotEmpty() && !filter.selectedSectors.contains("All") && !filter.selectedSectors.contains("All Sectors")) count++
  if (filter.indicatorConditions.isNotEmpty()) count++
  return count
}

fun evaluateStockConditions(item: GrowwStockItem, filter: GrowwFilterState): Boolean {
  val conditionResults = mutableListOf<Boolean>()

  if (filter.selectedMcaps.isNotEmpty() && !filter.selectedMcaps.contains(0.0)) {
    val mcapMatches = filter.selectedMcaps.any { mcapThreshold -> item.marketCapCrores >= mcapThreshold }
    conditionResults.add(mcapMatches)
  }

  if (filter.selectedVols.isNotEmpty() && !filter.selectedVols.contains(0.0)) {
    val volMatches = filter.selectedVols.any { volThreshold -> item.volumeChangePercent >= volThreshold }
    conditionResults.add(volMatches)
  }

  if (filter.selectedPriceRanges.isNotEmpty() && !filter.selectedPriceRanges.contains("ALL")) {
    val priceMatches = filter.selectedPriceRanges.any { rangeType ->
      when (rangeType) {
        "UNDER_100" -> item.ltp < 100.0
        "100_500" -> item.ltp in 100.0..500.0
        "500_2000" -> item.ltp in 500.0..2000.0
        "ABOVE_2000" -> item.ltp > 2000.0
        else -> true
      }
    }
    conditionResults.add(priceMatches)
  }

  if (filter.selectedRatings.isNotEmpty() && !filter.selectedRatings.contains("ALL")) {
    val itemRatingNorm = item.technicalRating.trim().replace(" ", "_").uppercase()
    val ratingMatches = filter.selectedRatings.any { r ->
      itemRatingNorm == r.trim().replace(" ", "_").uppercase()
    }
    conditionResults.add(ratingMatches)
  }

  if (filter.selectedFundamentalRatings.isNotEmpty() && !filter.selectedFundamentalRatings.contains("ALL")) {
    val itemFsNorm = item.fundamentalRating.trim().replace(" ", "_").uppercase()
    val fsMatches = itemFsNorm != "N/A" && filter.selectedFundamentalRatings.any { fs ->
      itemFsNorm == fs.trim().replace(" ", "_").uppercase()
    }
    conditionResults.add(fsMatches)
  }

  if (filter.selectedSectors.isNotEmpty() && !filter.selectedSectors.contains("All") && !filter.selectedSectors.contains("All Sectors")) {
    val sector = lookupSector(item.symbol)
    val sectorMatches = sector in filter.selectedSectors
    conditionResults.add(sectorMatches)
  }

  if (filter.indicatorConditions.isNotEmpty()) {
    val indicatorMatches = filter.indicatorConditions.all { cond ->
      GrowwIndicatorAttributeUtil.evaluateCondition(item, cond)
    }
    conditionResults.add(indicatorMatches)
  }

  if (conditionResults.isEmpty()) return true

  return when (filter.matchMode) {
    GrowwMatchMode.MATCH_ALL -> conditionResults.all { it }
    GrowwMatchMode.MATCH_ANY -> conditionResults.any { it }
    GrowwMatchMode.AT_LEAST_N -> {
      val required = filter.matchMinCount.coerceIn(1, conditionResults.size)
      conditionResults.count { it } >= required
    }
  }
}

fun applyGrowwFilters(items: List<GrowwStockItem>, filter: GrowwFilterState): List<GrowwStockItem> {
  return items.filter { item -> evaluateStockConditions(item, filter) }
}

enum class GrowwSortColumn(val label: String) {
  DEFAULT("Default"),
  STOCK_NAME("Stock"),
  LTP("LTP"),
  SPARKLINE("Trend"),
  PRICE_CHANGE("Price %"),
  VOLUME_CHANGE("Vol %"),
  DOWN_52W_HIGH("H%"),
  UP_52W_LOW("L%"),
  TECHNICAL_RATING("Rating"),
  FUNDAMENTAL_SCORE("FS")
}

enum class GrowwSortDirection {
  ASCENDING,
  DESCENDING
}

data class GrowwSortSpec(
  val column: GrowwSortColumn = GrowwSortColumn.DEFAULT,
  val direction: GrowwSortDirection = GrowwSortDirection.DESCENDING
)

val GROWW_MAX_STOCKS_CHOICES: List<Int?> = listOf(20, 50, 100, null)

fun computeSparklineTrendDeltaPercent(item: GrowwStockItem): Double {
  val pts = item.sparklinePoints
  if (pts.size >= 2) {
    val first = pts.first()
    val last = pts.last()
    if (first > 0f && first.isFinite() && last.isFinite()) {
      return ((last - first) / first).toDouble() * 100.0
    }
  }
  return item.priceChangePercent
}

fun technicalRatingSortRank(rating: String): Int {
  return when (rating.trim().replace("_", " ").uppercase()) {
    "STRONG BUY" -> 5
    "BUY" -> 4
    "NEUTRAL" -> 3
    "SELL" -> 2
    "STRONG SELL" -> 1
    else -> 0
  }
}

fun fundamentalRatingSortRank(rating: String): Int {
  return when (rating.trim().replace("_", " ").uppercase()) {
    "EXCELLENT" -> 5
    "VERY GOOD" -> 4
    "GOOD" -> 3
    "AVERAGE" -> 2
    "WEAK" -> 1
    else -> 0
  }
}

fun nextGrowwSortSpec(current: GrowwSortSpec, tappedColumn: GrowwSortColumn): GrowwSortSpec {
  if (tappedColumn == GrowwSortColumn.DEFAULT) {
    return GrowwSortSpec(GrowwSortColumn.DEFAULT, GrowwSortDirection.DESCENDING)
  }
  return if (current.column == tappedColumn) {
    val flipped = if (current.direction == GrowwSortDirection.DESCENDING) {
      GrowwSortDirection.ASCENDING
    } else {
      GrowwSortDirection.DESCENDING
    }
    GrowwSortSpec(column = tappedColumn, direction = flipped)
  } else {
    val initialDirection = if (tappedColumn == GrowwSortColumn.STOCK_NAME) {
      GrowwSortDirection.ASCENDING
    } else {
      GrowwSortDirection.DESCENDING
    }
    GrowwSortSpec(column = tappedColumn, direction = initialDirection)
  }
}

fun sortGrowwStockItems(items: List<GrowwStockItem>, sortSpec: GrowwSortSpec): List<GrowwStockItem> {
  if (items.size <= 1 || sortSpec.column == GrowwSortColumn.DEFAULT) return items
  val asc = sortSpec.direction == GrowwSortDirection.ASCENDING

  return when (sortSpec.column) {
    GrowwSortColumn.DEFAULT -> items
    GrowwSortColumn.STOCK_NAME -> items.sortedWith { a, b ->
      val cmp = a.symbol.trim().uppercase().compareTo(b.symbol.trim().uppercase())
      val tied = if (cmp != 0) cmp else a.companyName.trim().uppercase().compareTo(b.companyName.trim().uppercase())
      if (asc) tied else -tied
    }
    GrowwSortColumn.LTP -> items.sortedWith { a, b ->
      val cmp = a.ltp.compareTo(b.ltp)
      if (cmp != 0) (if (asc) cmp else -cmp) else a.symbol.uppercase().compareTo(b.symbol.uppercase())
    }
    GrowwSortColumn.SPARKLINE -> items.sortedWith { a, b ->
      val da = computeSparklineTrendDeltaPercent(a)
      val db = computeSparklineTrendDeltaPercent(b)
      val cmp = da.compareTo(db)
      if (cmp != 0) {
        if (asc) cmp else -cmp
      } else {
        val pc = a.priceChangePercent.compareTo(b.priceChangePercent)
        if (pc != 0) (if (asc) pc else -pc) else a.symbol.uppercase().compareTo(b.symbol.uppercase())
      }
    }
    GrowwSortColumn.PRICE_CHANGE -> items.sortedWith { a, b ->
      val cmp = a.priceChangePercent.compareTo(b.priceChangePercent)
      if (cmp != 0) (if (asc) cmp else -cmp) else a.symbol.uppercase().compareTo(b.symbol.uppercase())
    }
    GrowwSortColumn.VOLUME_CHANGE -> items.sortedWith { a, b ->
      val cmp = a.volumeChangePercent.compareTo(b.volumeChangePercent)
      if (cmp != 0) (if (asc) cmp else -cmp) else a.symbol.uppercase().compareTo(b.symbol.uppercase())
    }
    GrowwSortColumn.DOWN_52W_HIGH -> items.sortedWith { a, b ->
      val ha = GrowwIndicatorAttributeUtil.resolveDownFrom52WHighPct(a)
      val hb = GrowwIndicatorAttributeUtil.resolveDownFrom52WHighPct(b)
      when {
        ha != null && hb == null -> -1
        ha == null && hb != null -> 1
        ha == null && hb == null -> a.symbol.uppercase().compareTo(b.symbol.uppercase())
        else -> {
          val cmp = ha!!.compareTo(hb!!)
          if (cmp != 0) (if (asc) cmp else -cmp) else a.symbol.uppercase().compareTo(b.symbol.uppercase())
        }
      }
    }
    GrowwSortColumn.UP_52W_LOW -> items.sortedWith { a, b ->
      val la = GrowwIndicatorAttributeUtil.resolveUpFrom52WLowPct(a)
      val lb = GrowwIndicatorAttributeUtil.resolveUpFrom52WLowPct(b)
      when {
        la != null && lb == null -> -1
        la == null && lb != null -> 1
        la == null && lb == null -> a.symbol.uppercase().compareTo(b.symbol.uppercase())
        else -> {
          val cmp = la!!.compareTo(lb!!)
          if (cmp != 0) (if (asc) cmp else -cmp) else a.symbol.uppercase().compareTo(b.symbol.uppercase())
        }
      }
    }
    GrowwSortColumn.TECHNICAL_RATING -> items.sortedWith { a, b ->
      val cmp = technicalRatingSortRank(a.technicalRating).compareTo(technicalRatingSortRank(b.technicalRating))
      if (cmp != 0) {
        if (asc) cmp else -cmp
      } else {
        val pc = a.priceChangePercent.compareTo(b.priceChangePercent)
        if (pc != 0) (if (asc) pc else -pc) else a.symbol.uppercase().compareTo(b.symbol.uppercase())
      }
    }
    GrowwSortColumn.FUNDAMENTAL_SCORE -> items.sortedWith { a, b ->
      val aRank = fundamentalRatingSortRank(a.fundamentalRating)
      val bRank = fundamentalRatingSortRank(b.fundamentalRating)
      val aVerified = a.fundamentalScore != null || aRank > 0
      val bVerified = b.fundamentalScore != null || bRank > 0
      when {
        aVerified && !bVerified -> -1
        !aVerified && bVerified -> 1
        !aVerified && !bVerified -> {
          val pc = b.priceChangePercent.compareTo(a.priceChangePercent)
          if (pc != 0) pc else a.symbol.uppercase().compareTo(b.symbol.uppercase())
        }
        else -> {
          val aScore = a.fundamentalScore ?: (aRank * 3)
          val bScore = b.fundamentalScore ?: (bRank * 3)
          val scoreCmp = aScore.compareTo(bScore)
          if (scoreCmp != 0) {
            if (asc) scoreCmp else -scoreCmp
          } else {
            val aPct = a.fundamentalPercent ?: (aRank * 20.0)
            val bPct = b.fundamentalPercent ?: (bRank * 20.0)
            val pctCmp = aPct.compareTo(bPct)
            if (pctCmp != 0) (if (asc) pctCmp else -pctCmp) else a.symbol.uppercase().compareTo(b.symbol.uppercase())
          }
        }
      }
    }
  }
}

fun processGrowwScreenerResults(
  items: List<GrowwStockItem>,
  filter: GrowwFilterState,
  sortSpec: GrowwSortSpec,
  maxStocks: Int?
): List<GrowwStockItem> {
  val qualifying = applyGrowwFilters(items, filter)
  val sorted = sortGrowwStockItems(qualifying, sortSpec)
  return if (maxStocks != null && maxStocks > 0) sorted.take(maxStocks) else sorted
}
