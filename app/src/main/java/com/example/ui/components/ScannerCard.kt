package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Scanner
import com.example.data.model.Stock
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BearishRedDim
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.BullishGreenDim
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ThemeState
import com.example.util.FinancialCalculationUtil
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sortable columns for Pro Screener Results:
 * - Symbol
 * - Price Change (P%)
 * - Volume Change (V%)
 * - Technical Score/Rating (TS)
 * - Fundamental Growth Score (FS)
 */
enum class ScreenerSortColumn {
  SYMBOL,
  PRICE_CHANGE,
  VOLUME_CHANGE,
  DOWN_52W_HIGH,
  UP_52W_LOW,
  TECHNICAL_RATING,
  FUNDAMENTAL_GROWTH,
  PRICE
}

enum class ScreenerSortOrder {
  ASCENDING,
  DESCENDING
}

private data class ResolvedFundamentalCell(
  val scoreOutOf16: Int?,
  val percentage: Double?,
  val rating: String,
  val isVerified: Boolean
)

@Composable
fun ScannerCard(
  scanner: Scanner,
  stocksMap: Map<String, Stock>,
  watchlistSymbols: Set<String> = emptySet(),
  isDefault: Boolean = scanner.isDefault,
  onToggleWatchlist: (String) -> Unit = {},
  onStockClick: (Stock) -> Unit,
  onOpenChart: (Stock) -> Unit = onStockClick,
  onOpenTradingView: (Stock) -> Unit = {},
  onEditScanner: (Scanner) -> Unit = {},
  onSetDefaultScanner: (String) -> Unit = {},
  modifier: Modifier = Modifier
) {
  var isExpandedQuery by remember { mutableStateOf(false) }
  var sortColumn by remember { mutableStateOf(ScreenerSortColumn.PRICE_CHANGE) }
  var sortOrder by remember { mutableStateOf(ScreenerSortOrder.DESCENDING) }

  val isBullish = scanner.sentiment == "BULLISH"

  // Mathematical and technical score helpers
  fun getVolumeChangePercent(stock: Stock): Double? {
    return when {
      stock.avgVolume > 0L && stock.volume > 0L ->
        ((stock.volume - stock.avgVolume).toDouble() / stock.avgVolume.toDouble()) * 100.0
      stock.rVol > 0.0 && stock.rVol != 1.0 ->
        (stock.rVol - 1.0) * 100.0
      else -> null
    }
  }

  fun getDownFrom52WHighPercent(stock: Stock): Double? {
    return FinancialCalculationUtil.calculateDownFrom52WHighPct(stock.price, stock.high52W)
      ?: stock.extraIndicators.entries.firstOrNull { (k, _) ->
        val kl = k.trim().lowercase(Locale.US)
        kl == "h%" || kl == "h %" || kl == "52w high %"
      }?.value?.replace("%", "")?.replace(",", "")?.trim()?.toDoubleOrNull()
  }

  fun getUpFrom52WLowPercent(stock: Stock): Double? {
    return FinancialCalculationUtil.calculateUpFrom52WLowPct(stock.price, stock.low52W)
      ?: stock.extraIndicators.entries.firstOrNull { (k, _) ->
        val kl = k.trim().lowercase(Locale.US)
        kl == "l%" || kl == "l %" || kl == "52w low %"
      }?.value?.replace("%", "")?.replace(",", "")?.trim()?.toDoubleOrNull()
  }

  fun getTechnicalRatingWeight(stock: Stock): Int {
    val rating = stock.technicalRating.uppercase()
    return when {
      rating.contains("STRONG BUY") -> 5
      rating.contains("BUY") -> 4
      rating.contains("NEUTRAL") -> 3
      rating.contains("STRONG SELL") -> 1
      rating.contains("SELL") -> 2
      else -> 0
    }
  }

  fun resolveFundamentalCell(stock: Stock): ResolvedFundamentalCell {
    val fund = stock.fundamentals?.takeIf { it.isVerified }
      ?: com.example.data.network.FinancialFundamentalService.getCachedVerifiedFundamentals(stock.symbol)
    if (fund == null || !fund.isVerified) {
      return ResolvedFundamentalCell(
        scoreOutOf16 = null,
        percentage = null,
        rating = "N/A",
        isVerified = false
      )
    }
    val breakdown = fund.growthBreakdown
    if (breakdown.isNotEmpty()) {
      val computed = FinancialCalculationUtil.calculateSixteenPointGrowthScore(breakdown)
      if (!computed.isAllNa) {
        return ResolvedFundamentalCell(
          scoreOutOf16 = computed.totalScore,
          percentage = computed.percentage,
          rating = computed.rating,
          isVerified = true
        )
      }
    }
    val rawOverall = fund.overallScore
    if (rawOverall != null && rawOverall in 0..16) {
      val pct = (rawOverall / 16.0) * 100.0
      val band = when {
        pct >= 75.0 -> "Strong"
        pct >= 56.0 -> "Good"
        pct >= 37.5 -> "Average"
        else -> "Weak"
      }
      return ResolvedFundamentalCell(
        scoreOutOf16 = rawOverall,
        percentage = pct,
        rating = band,
        isVerified = true
      )
    }
    return ResolvedFundamentalCell(
      scoreOutOf16 = null,
      percentage = null,
      rating = "N/A",
      isVerified = false
    )
  }

  // Multi-column Ascending / Descending sorting + FS/TS Quick Add filter evaluation
  val resolvedStocks = remember(scanner.stockSymbols, scanner.chartinkQuery, stocksMap, sortColumn, sortOrder) {
    val list = scanner.stockSymbols
      .mapNotNull { stocksMap[it.uppercase()] }
      .filter { com.example.util.ScreenerConditionFilterUtil.matchesScoreFilters(it, scanner.chartinkQuery) }
    when (sortColumn) {
      ScreenerSortColumn.SYMBOL -> {
        if (sortOrder == ScreenerSortOrder.DESCENDING) {
          list.sortedByDescending { it.symbol }
        } else {
          list.sortedBy { it.symbol }
        }
      }
      ScreenerSortColumn.PRICE_CHANGE -> {
        if (sortOrder == ScreenerSortOrder.DESCENDING) {
          list.sortedByDescending { it.changePercent }
        } else {
          list.sortedBy { it.changePercent }
        }
      }
      ScreenerSortColumn.VOLUME_CHANGE -> {
        if (sortOrder == ScreenerSortOrder.DESCENDING) {
          list.sortedByDescending { getVolumeChangePercent(it) ?: Double.NEGATIVE_INFINITY }
        } else {
          list.sortedBy { getVolumeChangePercent(it) ?: Double.POSITIVE_INFINITY }
        }
      }
      ScreenerSortColumn.DOWN_52W_HIGH -> {
        if (sortOrder == ScreenerSortOrder.DESCENDING) {
          list.sortedByDescending { getDownFrom52WHighPercent(it) ?: Double.NEGATIVE_INFINITY }
        } else {
          list.sortedBy { getDownFrom52WHighPercent(it) ?: Double.POSITIVE_INFINITY }
        }
      }
      ScreenerSortColumn.UP_52W_LOW -> {
        if (sortOrder == ScreenerSortOrder.DESCENDING) {
          list.sortedByDescending { getUpFrom52WLowPercent(it) ?: Double.NEGATIVE_INFINITY }
        } else {
          list.sortedBy { getUpFrom52WLowPercent(it) ?: Double.POSITIVE_INFINITY }
        }
      }
      ScreenerSortColumn.TECHNICAL_RATING -> {
        if (sortOrder == ScreenerSortOrder.DESCENDING) {
          list.sortedWith(compareByDescending<Stock> { getTechnicalRatingWeight(it) }.thenByDescending { it.rsi })
        } else {
          list.sortedWith(compareBy<Stock> { getTechnicalRatingWeight(it) }.thenBy { it.rsi })
        }
      }
      ScreenerSortColumn.FUNDAMENTAL_GROWTH -> {
        if (sortOrder == ScreenerSortOrder.DESCENDING) {
          list.sortedByDescending { resolveFundamentalCell(it).scoreOutOf16 ?: Int.MIN_VALUE }
        } else {
          list.sortedBy { resolveFundamentalCell(it).scoreOutOf16 ?: Int.MAX_VALUE }
        }
      }
      ScreenerSortColumn.PRICE -> {
        if (sortOrder == ScreenerSortOrder.DESCENDING) {
          list.sortedByDescending { it.price }
        } else {
          list.sortedBy { it.price }
        }
      }
    }
  }

  fun toggleSort(targetColumn: ScreenerSortColumn) {
    if (sortColumn == targetColumn) {
      sortOrder = if (sortOrder == ScreenerSortOrder.DESCENDING) ScreenerSortOrder.ASCENDING else ScreenerSortOrder.DESCENDING
    } else {
      sortColumn = targetColumn
      sortOrder = if (targetColumn == ScreenerSortColumn.SYMBOL) ScreenerSortOrder.ASCENDING else ScreenerSortOrder.DESCENDING
    }
  }

  fun sortGlyph(column: ScreenerSortColumn): String {
    return if (sortColumn == column) {
      if (sortOrder == ScreenerSortOrder.DESCENDING) " ▾" else " ▴"
    } else {
      ""
    }
  }

  Card(
    modifier = modifier
      .fillMaxWidth()
      .testTag("scanner_card_${scanner.id}"),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
    border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceBorder)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp)
    ) {
      // Top header: Badges, Default indicator, and Action buttons (Edit Screener, Pin Default)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(6.dp))
              .background(if (isBullish) BullishGreenDim else BearishRedDim)
              .padding(horizontal = 8.dp, vertical = 4.dp)
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Icon(
                imageVector = if (isBullish) Icons.Default.TrendingUp else Icons.Default.TrendingDown,
                contentDescription = null,
                tint = if (isBullish) BullishGreen else BearishRed,
                modifier = Modifier.size(13.dp)
              )
              Text(
                text = scanner.sentiment,
                color = if (isBullish) BullishGreen else BearishRed,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }

          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(6.dp))
              .background(SurfaceElevated)
              .padding(horizontal = 8.dp, vertical = 4.dp)
          ) {
            Text(
              text = scanner.category,
              color = AccentCyan,
              fontSize = 10.sp,
              fontWeight = FontWeight.Medium
            )
          }

          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(6.dp))
              .background(AccentGold.copy(alpha = 0.16f))
              .padding(horizontal = 8.dp, vertical = 4.dp)
          ) {
            Text(
              text = scanner.timeframe,
              color = AccentGold,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold
            )
          }

          if (isDefault) {
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(AccentGold.copy(alpha = 0.25f))
                .border(1.dp, AccentGold, RoundedCornerShape(6.dp))
                .padding(horizontal = 7.dp, vertical = 3.dp)
                .testTag("default_screener_badge_${scanner.id}")
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
              ) {
                Icon(
                  imageVector = Icons.Default.Bookmark,
                  contentDescription = "Default Screener",
                  tint = AccentGold,
                  modifier = Modifier.size(11.dp)
                )
                Text(
                  text = "DEFAULT",
                  color = AccentGold,
                  fontSize = 9.sp,
                  fontWeight = FontWeight.ExtraBold
                )
              }
            }
          }
        }

        // Action controls: Edit Screener, Pin Default, and Hit count
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          // Edit Screener Button
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(6.dp))
              .background(SurfaceElevated)
              .border(1.dp, SurfaceBorder, RoundedCornerShape(6.dp))
              .clickable { onEditScanner(scanner) }
              .padding(horizontal = 8.dp, vertical = 4.dp)
              .testTag("edit_screener_btn_${scanner.id}"),
            contentAlignment = Alignment.Center
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = "Edit Screener",
                tint = AccentCyan,
                modifier = Modifier.size(12.dp)
              )
              Text(
                text = "Edit",
                color = AccentCyan,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }

          // Pin / Set Default Button
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(6.dp))
              .background(if (isDefault) AccentGold.copy(alpha = 0.2f) else SurfaceVariantDark)
              .border(1.dp, if (isDefault) AccentGold else SurfaceBorder, RoundedCornerShape(6.dp))
              .clickable { onSetDefaultScanner(scanner.id) }
              .padding(horizontal = 7.dp, vertical = 4.dp)
              .testTag("set_default_screener_btn_${scanner.id}"),
            contentAlignment = Alignment.Center
          ) {
            Icon(
              imageVector = if (isDefault) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
              contentDescription = if (isDefault) "Current Default" else "Set as Default",
              tint = if (isDefault) AccentGold else TextSecondary,
              modifier = Modifier.size(13.dp)
            )
          }

          // Hits badge
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(12.dp))
              .background(SurfaceVariantDark)
              .padding(horizontal = 9.dp, vertical = 4.dp)
          ) {
            Text(
              text = "${resolvedStocks.size} Hits",
              color = TextPrimary,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      // Scanner Title & Description
      Text(
        text = scanner.title,
        color = TextPrimary,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold
      )

      Spacer(modifier = Modifier.height(3.dp))

      Text(
        text = scanner.description,
        color = TextSecondary,
        fontSize = 11.sp,
        lineHeight = 15.sp
      )

      Spacer(modifier = Modifier.height(8.dp))

      // Formula Box with toggle
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(8.dp))
          .background(SurfaceVariantDark)
          .border(1.dp, SurfaceBorder, RoundedCornerShape(8.dp))
          .clickable { isExpandedQuery = !isExpandedQuery }
          .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Icon(
          imageVector = Icons.Default.Code,
          contentDescription = "Chartink Query",
          tint = AccentCyan,
          modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text = if (isExpandedQuery) scanner.chartinkQuery else scanner.chartinkQuery.take(52) + "...",
          color = if (ThemeState.isDayMode) Color(0xFF1E40AF) else Color(0xFF93C5FD),
          fontSize = 10.sp,
          fontFamily = FontFamily.Monospace,
          modifier = Modifier.weight(1f)
        )
        Icon(
          imageVector = if (isExpandedQuery) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
          contentDescription = if (isExpandedQuery) "Collapse" else "Expand",
          tint = TextMuted,
          modifier = Modifier.size(16.dp)
        )
      }

      Spacer(modifier = Modifier.height(6.dp))

      Text(
        text = "Tap any row for live chart & analysis • Tap headers to sort",
        color = TextMuted,
        fontSize = 9.5.sp
      )

      Spacer(modifier = Modifier.height(6.dp))

      // =========================================================================
      // MOBILE-OPTIMIZED PRO SCREENER RESULTS TABLE (7 COLUMNS):
      // [Symbol] | [P%] | [V%] | [H%] | [L%] | [TS] | [FS]
      // Fits mobile portrait screen cleanly without horizontal cutoff.
      // =========================================================================
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(8.dp))
          .border(1.dp, SurfaceBorder, RoundedCornerShape(8.dp))
      ) {
        // Table Header
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceElevated)
            .padding(horizontal = 6.dp, vertical = 9.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
          // 1. Symbol
          Text(
            text = "Symbol${sortGlyph(ScreenerSortColumn.SYMBOL)}",
            color = if (sortColumn == ScreenerSortColumn.SYMBOL) AccentCyan else TextPrimary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
              .weight(1.05f)
              .clickable { toggleSort(ScreenerSortColumn.SYMBOL) }
              .testTag("sort_col_symbol")
          )

          // 2. P% (Price Change %)
          Text(
            text = "P%${sortGlyph(ScreenerSortColumn.PRICE_CHANGE)}",
            color = if (sortColumn == ScreenerSortColumn.PRICE_CHANGE) AccentCyan else TextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
              .weight(0.84f)
              .clickable { toggleSort(ScreenerSortColumn.PRICE_CHANGE) }
              .testTag("sort_col_price_change")
          )

          // 3. V% (Volume Change %)
          Text(
            text = "V%${sortGlyph(ScreenerSortColumn.VOLUME_CHANGE)}",
            color = if (sortColumn == ScreenerSortColumn.VOLUME_CHANGE) AccentCyan else TextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
              .weight(0.82f)
              .clickable { toggleSort(ScreenerSortColumn.VOLUME_CHANGE) }
              .testTag("sort_col_volume_change")
          )

          // 4. H% (Down from 52W High %)
          Text(
            text = "H%${sortGlyph(ScreenerSortColumn.DOWN_52W_HIGH)}",
            color = if (sortColumn == ScreenerSortColumn.DOWN_52W_HIGH) AccentCyan else TextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
              .weight(0.76f)
              .clickable { toggleSort(ScreenerSortColumn.DOWN_52W_HIGH) }
              .testTag("sort_col_down_52w_high")
          )

          // 5. L% (Up from 52W Low %)
          Text(
            text = "L%${sortGlyph(ScreenerSortColumn.UP_52W_LOW)}",
            color = if (sortColumn == ScreenerSortColumn.UP_52W_LOW) AccentCyan else TextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
              .weight(0.76f)
              .clickable { toggleSort(ScreenerSortColumn.UP_52W_LOW) }
              .testTag("sort_col_up_52w_low")
          )

          // 6. TS (Technical Score / Rating)
          Text(
            text = "TS${sortGlyph(ScreenerSortColumn.TECHNICAL_RATING)}",
            color = if (sortColumn == ScreenerSortColumn.TECHNICAL_RATING) AccentCyan else TextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
              .weight(0.88f)
              .clickable { toggleSort(ScreenerSortColumn.TECHNICAL_RATING) }
              .testTag("sort_col_technical_rating")
          )

          // 7. FS (Fundamental Growth Score)
          Text(
            text = "FS${sortGlyph(ScreenerSortColumn.FUNDAMENTAL_GROWTH)}",
            color = if (sortColumn == ScreenerSortColumn.FUNDAMENTAL_GROWTH) AccentCyan else TextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
              .weight(0.95f)
              .clickable { toggleSort(ScreenerSortColumn.FUNDAMENTAL_GROWTH) }
              .testTag("sort_col_fundamental_growth")
          )
        }

        HorizontalDivider(thickness = 1.dp, color = SurfaceBorder)

        // Table Rows
        if (resolvedStocks.isEmpty()) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .background(SurfaceDark)
              .padding(vertical = 16.dp, horizontal = 12.dp),
            contentAlignment = Alignment.Center
          ) {
            Text(
              text = "No stocks match the active FS / TS filter conditions",
              color = TextMuted,
              fontSize = 11.sp,
              textAlign = TextAlign.Center
            )
          }
        } else {
        resolvedStocks.forEachIndexed { idx, stock ->
          val rowBg = if (idx % 2 == 0) SurfaceDark else SurfaceVariantDark
          val volPct = getVolumeChangePercent(stock)
          val downHighPct = getDownFrom52WHighPercent(stock)
          val upLowPct = getUpFrom52WLowPercent(stock)
          val fundCell = resolveFundamentalCell(stock)

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .background(rowBg)
              .clickable { onStockClick(stock) }
              .padding(horizontal = 6.dp, vertical = 6.dp)
              .testTag("scanner_stock_row_${stock.symbol}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
          ) {
            // 1. Symbol
            Box(
              modifier = Modifier
                .weight(1.05f)
                .testTag("screener_symbol_tv_${stock.symbol}"),
              contentAlignment = Alignment.CenterStart
            ) {
              Text(
                text = stock.symbol,
                color = AccentCyan,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }

            // 2. P% (Price Change %)
            Box(
              modifier = Modifier.weight(0.84f),
              contentAlignment = Alignment.CenterEnd
            ) {
              val isPos = stock.changePercent >= 0.0
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(4.dp))
                  .background(if (isPos) BullishGreenDim else BearishRedDim)
                  .padding(horizontal = 3.dp, vertical = 2.dp)
              ) {
                Text(
                  text = "${if (isPos) "+" else ""}${String.format(Locale.US, "%.1f", stock.changePercent)}%",
                  color = if (isPos) BullishGreen else BearishRed,
                  fontSize = 8.5.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  softWrap = false
                )
              }
            }

            // 3. V% (Volume Change %)
            Box(
              modifier = Modifier.weight(0.82f),
              contentAlignment = Alignment.CenterEnd
            ) {
              if (volPct != null) {
                Text(
                  text = "${if (volPct >= 0) "+" else ""}${String.format(Locale.US, "%.0f", volPct)}%",
                  color = if (volPct >= 0) AccentCyan else BearishRed,
                  fontSize = 8.5.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  softWrap = false
                )
              } else {
                Text(
                  text = "N/A",
                  color = TextMuted,
                  fontSize = 8.5.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1
                )
              }
            }

            // 4. H% (Down from 52W High %)
            Box(
              modifier = Modifier
                .weight(0.76f)
                .testTag("screener_h_pct_${stock.symbol}"),
              contentAlignment = Alignment.CenterEnd
            ) {
              if (downHighPct != null) {
                val hColor = when {
                  downHighPct >= -5.0 -> BullishGreen
                  downHighPct >= -20.0 -> AccentGold
                  else -> BearishRed
                }
                Text(
                  text = String.format(Locale.US, "%.1f%%", downHighPct),
                  color = hColor,
                  fontSize = 8.5.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  softWrap = false
                )
              } else {
                Text(
                  text = "N/A",
                  color = TextMuted,
                  fontSize = 8.5.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1
                )
              }
            }

            // 5. L% (Up from 52W Low %)
            Box(
              modifier = Modifier
                .weight(0.76f)
                .testTag("screener_l_pct_${stock.symbol}"),
              contentAlignment = Alignment.CenterEnd
            ) {
              if (upLowPct != null) {
                val lColor = if (upLowPct >= 0.0) BullishGreen else BearishRed
                Text(
                  text = "${if (upLowPct >= 0.0) "+" else ""}${String.format(Locale.US, "%.1f", upLowPct)}%",
                  color = lColor,
                  fontSize = 8.5.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  softWrap = false
                )
              } else {
                Text(
                  text = "N/A",
                  color = TextMuted,
                  fontSize = 8.5.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1
                )
              }
            }

            // 6. TS (Technical Score / Rating)
            Box(
              modifier = Modifier.weight(0.88f),
              contentAlignment = Alignment.Center
            ) {
              val isStrongBuy = stock.technicalRating.contains("Strong Buy", ignoreCase = true)
              val isBuy = stock.technicalRating.contains("Buy", ignoreCase = true)
              val isSell = stock.technicalRating.contains("Sell", ignoreCase = true)
              val shortTs = when {
                isStrongBuy -> "STR BUY"
                isBuy -> "BUY"
                stock.technicalRating.contains("Strong Sell", ignoreCase = true) -> "STR SELL"
                isSell -> "SELL"
                else -> "NEUTRAL"
              }
              val badgeColor = when {
                isStrongBuy -> BullishGreen
                isBuy -> Color(0xFF22C55E)
                isSell -> BearishRed
                else -> AccentGold
              }
              val badgeBg = when {
                isBuy -> BullishGreenDim
                isSell -> BearishRedDim
                else -> AccentGold.copy(alpha = 0.16f)
              }

              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(4.dp))
                  .background(badgeBg)
                  .padding(horizontal = 3.dp, vertical = 2.dp)
              ) {
                Text(
                  text = shortTs,
                  color = badgeColor,
                  fontSize = 7.8.sp,
                  fontWeight = FontWeight.ExtraBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  softWrap = false
                )
              }
            }

            // 7. FS (Verified 16-Point Fundamental Score)
            Box(
              modifier = Modifier.weight(0.95f),
              contentAlignment = Alignment.Center
            ) {
              if (fundCell.isVerified && fundCell.scoreOutOf16 != null && fundCell.percentage != null) {
                val fsColor = when (fundCell.rating) {
                  "Strong" -> BullishGreen
                  "Good" -> AccentCyan
                  "Average" -> AccentGold
                  else -> BearishRed
                }
                Box(
                  modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(fsColor.copy(alpha = 0.14f))
                    .border(0.6.dp, fsColor.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 3.dp, vertical = 1.5.dp),
                  contentAlignment = Alignment.Center
                ) {
                  Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                      text = "${fundCell.scoreOutOf16}/16",
                      color = fsColor,
                      fontSize = 8.5.sp,
                      fontWeight = FontWeight.ExtraBold,
                      maxLines = 1,
                      softWrap = false
                    )
                    Text(
                      text = "${fundCell.rating.uppercase(Locale.US)} ${fundCell.percentage.roundToInt()}%",
                      color = fsColor.copy(alpha = 0.9f),
                      fontSize = 6.8.sp,
                      fontWeight = FontWeight.Bold,
                      maxLines = 1,
                      softWrap = false
                    )
                  }
                }
              } else {
                Text(
                  text = "N/A",
                  color = TextMuted,
                  fontSize = 8.5.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1
                )
              }
            }
          }

          if (idx < resolvedStocks.lastIndex) {
            HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorder)
          }
        }
        }
      }
    }
  }
}
