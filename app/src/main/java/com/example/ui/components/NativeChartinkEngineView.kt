package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AtlasOptionalColumns
import com.example.data.model.Dashboard
import com.example.data.model.Scanner
import com.example.data.model.ScannerCustomVersion
import com.example.data.model.Stock
import com.example.data.network.FinancialFundamentalService
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BearishRedDim
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.BullishGreenDim
import com.example.ui.theme.OnPrimaryGreen
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.FinancialCalculationUtil
import com.example.util.ScreenerConditionFilterUtil
import com.example.util.WebViewStabilityHelper
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

private enum class NativeWebCol {
  SYMBOL,
  P_CHG,
  V_CHG,
  H_PCT,
  L_PCT,
  TS,
  FS,
  LTP,
  RSI,
  VWAP,
  RVOL,
  OHLC
}

private data class NativeSortState(
  val col: NativeWebCol = NativeWebCol.P_CHG,
  val descending: Boolean = true
)

private data class NativeFsResolved(
  val verified: Boolean,
  val score: Int?,
  val pct: Double?,
  val rating: String
)

/**
 * Pure Jetpack Compose rendering of the Exact Chartink Pro Web Engine (#488230 / #497169).
 * Runs with zero Chromium WebView renderer processes, eliminating `aw_browser_terminator.cc`
 * `code -1` crashes on virtualized/cloud emulators or after WebView crash recovery.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeChartinkEngineView(
  currentUrl: String,
  dashboards: List<Dashboard>,
  stocks: List<Stock>,
  lastUpdatedText: String,
  isRefreshing: Boolean,
  hasCrashedWebView: Boolean,
  onRefreshTriggered: () -> Unit,
  onStockClicked: (
    symbol: String,
    name: String,
    priceStr: String,
    perChgStr: String,
    volumeStr: String,
    extraIndicatorsJson: String
  ) -> Unit,
  onSwitchToAtlas: () -> Unit,
  onRetryLiveWeb: (() -> Unit)? = null,
  savedScannerVersions: Map<String, List<ScannerCustomVersion>> = emptyMap(),
  onSaveCustomizedScanner: ((Scanner, Boolean) -> Unit)? = null,
  onSaveScannerVersion: ((Scanner, String) -> Unit)? = null,
  onRestoreScannerVersion: ((scannerId: String, versionId: String) -> Unit)? = null,
  onDeleteScannerVersion: ((scannerId: String, versionId: String) -> Unit)? = null,
  onRestoreDefaultScanner: ((scannerId: String) -> Unit)? = null,
  onGetBaselineScanner: (scannerId: String) -> Scanner? = { null },
  refreshIntervalSec: Int = 60,
  onSelectRefreshInterval: ((Int) -> Unit)? = null,
  modifier: Modifier = Modifier
) {
  var filterQuery by remember { mutableStateOf("") }
  val sortStates = remember { mutableStateMapOf<String, NativeSortState>() }
  var editingScannerId by remember { mutableStateOf<String?>(null) }

  // Keep Chartink anchored exclusively to supported Atlas Dashboard #488230
  val activeDashboard = remember(dashboards) {
    dashboards.find { it.id == "488230" } ?: dashboards.firstOrNull()
  }

  val stocksMap = remember(stocks) {
    stocks.associateBy { it.symbol.uppercase(Locale.US) }
  }

  val editingScanner = remember(editingScannerId, activeDashboard) {
    editingScannerId?.let { id -> activeDashboard?.scanners?.find { it.id == id } }
  }

  if (editingScanner != null && onSaveCustomizedScanner != null) {
    AtlasScannerCustomizeDialog(
      scanner = editingScanner,
      baselineScanner = onGetBaselineScanner(editingScanner.id),
      savedVersions = savedScannerVersions[editingScanner.id].orEmpty(),
      isCurrentlyDefault = editingScanner.isDefault,
      onDismiss = { editingScannerId = null },
      onSaveCustomized = { updated, setAsDefault ->
        onSaveCustomizedScanner(updated, setAsDefault)
      },
      onSaveVersion = { snapshot, name ->
        onSaveScannerVersion?.invoke(snapshot, name)
      },
      onRestoreVersion = { versionId ->
        onRestoreScannerVersion?.invoke(editingScanner.id, versionId)
      },
      onDeleteVersion = { versionId ->
        onDeleteScannerVersion?.invoke(editingScanner.id, versionId)
      },
      onRestoreDefault = {
        onRestoreDefaultScanner?.invoke(editingScanner.id)
      }
    )
  }

  val filteredScanners = remember(activeDashboard, stocksMap, filterQuery) {
    val q = filterQuery.trim().lowercase(Locale.US)
    val scanners = activeDashboard?.scanners.orEmpty()
    scanners.mapNotNull { scanner ->
      val matchingStocks = scanner.stockSymbols
        .mapNotNull { sym -> stocksMap[sym.uppercase(Locale.US)] }
        .filter { stock ->
          if (scanner.isCustomized) {
            ScreenerConditionFilterUtil.matchesScannerConditions(
              stock = stock,
              chartinkQuery = scanner.chartinkQuery,
              matchAll = scanner.matchAll
            )
          } else {
            ScreenerConditionFilterUtil.matchesScoreFilters(stock, scanner.chartinkQuery)
          }
        }
        .filter { st ->
          q.isBlank() ||
            st.symbol.lowercase(Locale.US).contains(q) ||
            st.name.lowercase(Locale.US).contains(q) ||
            scanner.title.lowercase(Locale.US).contains(q)
        }
      if (q.isNotBlank() && matchingStocks.isEmpty()) {
        null
      } else {
        scanner to matchingStocks
      }
    }
  }

  PullToRefreshBox(
    isRefreshing = isRefreshing,
    onRefresh = onRefreshTriggered,
    modifier = modifier
      .fillMaxSize()
      .background(BackgroundDark)
      .testTag("native_atlas_pull_to_refresh")
  ) {
  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .background(BackgroundDark)
      .testTag("native_chartink_engine_list"),
    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 3.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp)
  ) {
    // Compact Header Card matching Chartink Atlas Dashboard #488230
    item(key = "native_topbar_card") {
      Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = BorderStroke(0.8.dp, SurfaceBorder),
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Row(
              modifier = Modifier.weight(1f),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              Box(
                modifier = Modifier
                  .size(6.dp)
                  .clip(CircleShape)
                  .background(BullishGreen)
              )
              Text(
                text = activeDashboard?.title ?: "Chartink Atlas Dashboard (#488230)",
                color = TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
              )
            }
            Row(
              horizontalArrangement = Arrangement.spacedBy(3.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(3.dp))
                  .background(BullishGreenDim)
                  .border(0.6.dp, BullishGreen, RoundedCornerShape(3.dp))
                  .padding(horizontal = 4.dp, vertical = 1.dp)
              ) {
                Text(
                  text = "LIVE SYNC",
                  color = BullishGreen,
                  fontSize = 7.5.sp,
                  fontWeight = FontWeight.ExtraBold
                )
              }
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(3.dp))
                  .background(AccentGold.copy(alpha = 0.16f))
                  .padding(horizontal = 4.dp, vertical = 1.dp)
              ) {
                Text(
                  text = "#${activeDashboard?.id ?: "488230"}",
                  color = AccentGold,
                  fontSize = 8.sp,
                  fontWeight = FontWeight.Bold
                )
              }
              if (onRetryLiveWeb != null) {
                Box(
                  modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(AccentCyan.copy(alpha = 0.16f))
                    .border(0.6.dp, AccentCyan, RoundedCornerShape(3.dp))
                    .clickable { onRetryLiveWeb() }
                    .padding(horizontal = 5.dp, vertical = 1.dp)
                    .testTag("atlas_retry_live_web_btn")
                ) {
                  Text(
                    text = "Live Web",
                    color = AccentCyan,
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.ExtraBold
                  )
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Box(
              modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(SurfaceVariantDark)
                .border(0.8.dp, SurfaceBorder, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp),
              contentAlignment = Alignment.CenterStart
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
              ) {
                Icon(
                  imageVector = Icons.Default.Search,
                  contentDescription = "Search symbols",
                  tint = TextSecondary,
                  modifier = Modifier.size(13.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                  if (filterQuery.isEmpty()) {
                    Text(
                      text = "Filter symbol / scan...",
                      color = TextMuted,
                      fontSize = 11.sp,
                      maxLines = 1
                    )
                  }
                  BasicTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(
                      color = TextPrimary,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(AccentCyan),
                    modifier = Modifier
                      .fillMaxWidth()
                      .testTag("native_engine_filter_input")
                  )
                }
              }
            }

            Box(
              modifier = Modifier
                .height(32.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(BullishGreen)
                .clickable { onRefreshTriggered() }
                .padding(horizontal = 9.dp)
                .testTag("native_engine_refresh_btn"),
              contentAlignment = Alignment.Center
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
              ) {
                Icon(
                  imageVector = Icons.Default.Refresh,
                  contentDescription = "Refresh quotes",
                  tint = OnPrimaryGreen,
                  modifier = Modifier.size(12.dp)
                )
                Text(
                  text = if (isRefreshing) "Syncing" else "Refresh",
                  color = OnPrimaryGreen,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold
                )
              }
            }
          }

          // Subtle Last Updated timestamp & fast live-refresh interval selector
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            val formattedUpdated = lastUpdatedText.trim().let { raw ->
              if (raw.isBlank()) "Pull down to refresh live quotes"
              else if (raw.startsWith("Last", ignoreCase = true) || raw.startsWith("Updated", ignoreCase = true)) raw
              else "Last updated: $raw"
            }
            Text(
              text = formattedUpdated,
              color = TextMuted,
              fontSize = 9.5.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier
                .weight(1f)
                .testTag("native_atlas_last_updated")
            )
            if (onSelectRefreshInterval != null) {
              Spacer(modifier = Modifier.width(6.dp))
              Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                listOf(60, 120, 180).forEach { sec ->
                  val isSelected = refreshIntervalSec == sec
                  Box(
                    modifier = Modifier
                      .clip(RoundedCornerShape(4.dp))
                      .background(if (isSelected) BullishGreenDim else SurfaceVariantDark)
                      .border(
                        width = 0.6.dp,
                        color = if (isSelected) BullishGreen else SurfaceBorder,
                        shape = RoundedCornerShape(4.dp)
                      )
                      .clickable { onSelectRefreshInterval(sec) }
                      .padding(horizontal = 5.dp, vertical = 1.5.dp)
                      .testTag("atlas_refresh_interval_${sec}s")
                  ) {
                    Text(
                      text = "${sec / 60}m",
                      color = if (isSelected) BullishGreen else TextSecondary,
                      fontSize = 8.5.sp,
                      fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    if (filteredScanners.isEmpty()) {
      item(key = "native_empty_state") {
        Card(
          shape = RoundedCornerShape(10.dp),
          colors = CardDefaults.cardColors(containerColor = SurfaceDark),
          border = BorderStroke(1.dp, SurfaceBorder),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Text(
              text = "No matching scans or symbols",
              color = TextPrimary,
              fontSize = 13.sp,
              fontWeight = FontWeight.Bold
            )
            Text(
              text = "Clear your filter or tap Refresh to update NSE/BSE quotes.",
              color = TextSecondary,
              fontSize = 11.sp,
              textAlign = TextAlign.Center
            )
          }
        }
      }
    } else {
      items(filteredScanners, key = { it.first.id }) { (scanner, matchingStocks) ->
        val currentSort = sortStates[scanner.id] ?: NativeSortState()
        NativeScannerWidgetCard(
          scanner = scanner,
          stocks = matchingStocks,
          sortState = currentSort,
          onHeaderClick = { col ->
            val next = if (currentSort.col == col) {
              currentSort.copy(descending = !currentSort.descending)
            } else {
              NativeSortState(col = col, descending = col != NativeWebCol.SYMBOL)
            }
            sortStates[scanner.id] = next
          },
          onEditClick = if (onSaveCustomizedScanner != null) {
            { editingScannerId = scanner.id }
          } else {
            null
          },
          onStockClicked = onStockClicked
        )
      }
    }
  }
  }
}

@Composable
private fun NativeScannerWidgetCard(
  scanner: Scanner,
  stocks: List<Stock>,
  sortState: NativeSortState,
  onHeaderClick: (NativeWebCol) -> Unit,
  onEditClick: (() -> Unit)? = null,
  onStockClicked: (
    symbol: String,
    name: String,
    priceStr: String,
    perChgStr: String,
    volumeStr: String,
    extraIndicatorsJson: String
  ) -> Unit
) {
  val sortedStocks = remember(stocks, sortState) {
    val dirMul = if (sortState.descending) -1 else 1
    stocks.sortedWith { a, b ->
      val cmp = when (sortState.col) {
        NativeWebCol.SYMBOL -> a.symbol.compareTo(b.symbol)
        NativeWebCol.P_CHG -> a.changePercent.compareTo(b.changePercent)
        NativeWebCol.V_CHG -> {
          val va = computeVolChgPct(a) ?: if (sortState.descending) -1e15 else 1e15
          val vb = computeVolChgPct(b) ?: if (sortState.descending) -1e15 else 1e15
          va.compareTo(vb)
        }
        NativeWebCol.H_PCT -> {
          val ha = FinancialCalculationUtil.calculateDownFrom52WHighPct(a.price, a.high52W)
            ?: if (sortState.descending) -1e15 else 1e15
          val hb = FinancialCalculationUtil.calculateDownFrom52WHighPct(b.price, b.high52W)
            ?: if (sortState.descending) -1e15 else 1e15
          ha.compareTo(hb)
        }
        NativeWebCol.L_PCT -> {
          val la = FinancialCalculationUtil.calculateUpFrom52WLowPct(a.price, a.low52W)
            ?: if (sortState.descending) -1e15 else 1e15
          val lb = FinancialCalculationUtil.calculateUpFrom52WLowPct(b.price, b.low52W)
            ?: if (sortState.descending) -1e15 else 1e15
          la.compareTo(lb)
        }
        NativeWebCol.TS -> computeTsWeight(a.technicalRating).compareTo(computeTsWeight(b.technicalRating))
        NativeWebCol.FS -> {
          val fa = resolveNativeFs(a).let { if (it.verified) (it.score ?: 0).toDouble() else if (sortState.descending) -1e9 else 1e9 }
          val fb = resolveNativeFs(b).let { if (it.verified) (it.score ?: 0).toDouble() else if (sortState.descending) -1e9 else 1e9 }
          fa.compareTo(fb)
        }
        NativeWebCol.LTP -> a.price.compareTo(b.price)
        NativeWebCol.RSI -> a.rsi.compareTo(b.rsi)
        NativeWebCol.VWAP -> a.vwap.compareTo(b.vwap)
        NativeWebCol.RVOL -> a.rVol.compareTo(b.rVol)
        NativeWebCol.OHLC -> computeOhlcAvg(a).compareTo(computeOhlcAvg(b))
      }
      cmp * dirMul
    }
  }

  val activeOptionalCols = scanner.optionalColumns
  val hasOptionalCols = activeOptionalCols.isNotEmpty()
  val horizontalScrollState = rememberScrollState()

  Card(
    shape = RoundedCornerShape(10.dp),
    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
    border = BorderStroke(1.dp, SurfaceBorder),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("native_widget_${scanner.id}")
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      // Widget Header
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(SurfaceElevated)
          .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = scanner.title,
          color = TextPrimary,
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Row(
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          if (scanner.isCustomized) {
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(BullishGreenDim)
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .testTag("custom_badge_${scanner.id}")
            ) {
              Text("CUSTOM", color = BullishGreen, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold)
            }
          }
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(4.dp))
              .background(AccentGold.copy(alpha = 0.16f))
              .padding(horizontal = 5.dp, vertical = 2.dp)
          ) {
            Text(scanner.timeframe, color = AccentGold, fontSize = 9.sp, fontWeight = FontWeight.Bold)
          }
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(4.dp))
              .background(AccentCyan.copy(alpha = 0.14f))
              .padding(horizontal = 5.dp, vertical = 2.dp)
          ) {
            Text("${sortedStocks.size} Hits", color = AccentCyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
          }
          if (onEditClick != null) {
            Row(
              modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(SurfaceVariantDark)
                .border(0.6.dp, SurfaceBorder, RoundedCornerShape(4.dp))
                .clickable { onEditClick() }
                .padding(horizontal = 5.dp, vertical = 2.dp)
                .testTag("edit_scanner_btn_${scanner.id}"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
              Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = "Edit and customize ${scanner.title}",
                tint = AccentCyan,
                modifier = Modifier.size(10.dp)
              )
              Text("Edit", color = AccentCyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
          }
        }
      }

      // Query strip
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .background(AccentCyan.copy(alpha = 0.07f))
          .padding(horizontal = 10.dp, vertical = 4.dp)
      ) {
        Text(
          text = scanner.chartinkQuery,
          color = AccentCyan,
          fontFamily = FontFamily.Monospace,
          fontSize = 9.5.sp,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }

      // Default 7-Column Table Header: Symbol | P% | V% | H% | L% | TS | FS
      // When user explicitly enables optional columns, preserve the exact 7 defaults first + append optional columns.
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .then(if (hasOptionalCols) Modifier.horizontalScroll(horizontalScrollState) else Modifier)
          .background(SurfaceVariantDark)
          .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        if (!hasOptionalCols) {
          NativeColHeader("Symbol", NativeWebCol.SYMBOL, sortState, TextAlign.Start, Modifier.weight(0.19f), onHeaderClick)
          NativeColHeader("P%", NativeWebCol.P_CHG, sortState, TextAlign.End, Modifier.weight(0.14f), onHeaderClick)
          NativeColHeader("V%", NativeWebCol.V_CHG, sortState, TextAlign.End, Modifier.weight(0.13f), onHeaderClick)
          NativeColHeader("H%", NativeWebCol.H_PCT, sortState, TextAlign.End, Modifier.weight(0.12f), onHeaderClick)
          NativeColHeader("L%", NativeWebCol.L_PCT, sortState, TextAlign.End, Modifier.weight(0.12f), onHeaderClick)
          NativeColHeader("TS", NativeWebCol.TS, sortState, TextAlign.Center, Modifier.weight(0.14f), onHeaderClick)
          NativeColHeader("FS", NativeWebCol.FS, sortState, TextAlign.Center, Modifier.weight(0.16f), onHeaderClick)
        } else {
          NativeColHeader("Symbol", NativeWebCol.SYMBOL, sortState, TextAlign.Start, Modifier.width(74.dp), onHeaderClick)
          NativeColHeader("P%", NativeWebCol.P_CHG, sortState, TextAlign.End, Modifier.width(52.dp), onHeaderClick)
          NativeColHeader("V%", NativeWebCol.V_CHG, sortState, TextAlign.End, Modifier.width(48.dp), onHeaderClick)
          NativeColHeader("H%", NativeWebCol.H_PCT, sortState, TextAlign.End, Modifier.width(46.dp), onHeaderClick)
          NativeColHeader("L%", NativeWebCol.L_PCT, sortState, TextAlign.End, Modifier.width(48.dp), onHeaderClick)
          NativeColHeader("TS", NativeWebCol.TS, sortState, TextAlign.Center, Modifier.width(54.dp), onHeaderClick)
          NativeColHeader("FS", NativeWebCol.FS, sortState, TextAlign.Center, Modifier.width(60.dp), onHeaderClick)
          activeOptionalCols.forEach { opt ->
            val (label, colEnum) = optionalColMeta(opt)
            if (colEnum != null) {
              NativeColHeader(label, colEnum, sortState, TextAlign.End, Modifier.width(56.dp), onHeaderClick)
            }
          }
        }
      }

      HorizontalDivider(color = SurfaceBorder, thickness = 0.6.dp)

      if (sortedStocks.isEmpty()) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
          contentAlignment = Alignment.Center
        ) {
          Text(
            text = "No qualifying stocks found",
            color = TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
          )
        }
      } else {
        sortedStocks.forEachIndexed { idx, stock ->
          NativeStockTableRow(
            stock = stock,
            isEven = idx % 2 == 1,
            optionalColumns = activeOptionalCols,
            horizontalScrollState = if (hasOptionalCols) horizontalScrollState else null,
            onClick = {
              val volChg = computeVolChgPct(stock)
              val hPct = FinancialCalculationUtil.calculateDownFrom52WHighPct(stock.price, stock.high52W)
              val lPct = FinancialCalculationUtil.calculateUpFrom52WLowPct(stock.price, stock.low52W)
              val fs = resolveNativeFs(stock)
              val extraJson = JSONObject().apply {
                put("P%", String.format(Locale.US, "%+.2f%%", stock.changePercent))
                put("V%", if (volChg != null) String.format(Locale.US, "%+.1f%%", volChg) else "N/A")
                put("H%", if (hPct != null) String.format(Locale.US, "%.1f%%", hPct) else "N/A")
                put("L%", if (lPct != null) String.format(Locale.US, "%+.1f%%", lPct) else "N/A")
                put("TS", stock.technicalRating.ifBlank { "N/A" })
                put("FS", if (fs.verified && fs.score != null) "${fs.score}/16 (${fs.rating})" else "N/A")
              }.toString()
              onStockClicked(
                stock.symbol,
                stock.name,
                stock.price.toString(),
                stock.changePercent.toString(),
                stock.volume.toString(),
                extraJson
              )
            }
          )
          if (idx < sortedStocks.lastIndex) {
            HorizontalDivider(color = SurfaceBorder.copy(alpha = 0.5f), thickness = 0.5.dp)
          }
        }
      }
    }
  }
}

@Composable
private fun NativeColHeader(
  label: String,
  col: NativeWebCol,
  sortState: NativeSortState,
  align: TextAlign,
  modifier: Modifier,
  onClick: (NativeWebCol) -> Unit
) {
  val active = sortState.col == col
  val glyph = if (!active) "" else if (sortState.descending) " ▾" else " ▴"
  Text(
    text = "$label$glyph",
    color = if (active) AccentCyan else TextSecondary,
    fontSize = 9.5.sp,
    fontWeight = FontWeight.ExtraBold,
    textAlign = align,
    maxLines = 1,
    softWrap = false,
    modifier = modifier
      .clickable { onClick(col) }
      .padding(vertical = 2.dp)
  )
}

@Composable
private fun NativeStockTableRow(
  stock: Stock,
  isEven: Boolean,
  optionalColumns: List<String> = emptyList(),
  horizontalScrollState: androidx.compose.foundation.ScrollState? = null,
  onClick: () -> Unit
) {
  val volChg = computeVolChgPct(stock)
  val hPct = FinancialCalculationUtil.calculateDownFrom52WHighPct(stock.price, stock.high52W)
  val lPct = FinancialCalculationUtil.calculateUpFrom52WLowPct(stock.price, stock.low52W)
  val fs = resolveNativeFs(stock)

  val pPos = stock.changePercent >= 0.0
  val tsUpper = stock.technicalRating.uppercase(Locale.US).trim()
  val (tsLabel, tsBg, tsFg) = when {
    tsUpper.contains("STRONG BUY") -> Triple("STR BUY", BullishGreenDim, BullishGreen)
    tsUpper.contains("BUY") -> Triple("BUY", BullishGreenDim, BullishGreen)
    tsUpper.contains("STRONG SELL") -> Triple("STR SELL", BearishRedDim, BearishRed)
    tsUpper.contains("SELL") -> Triple("SELL", BearishRedDim, BearishRed)
    tsUpper.isNotBlank() -> Triple("NEUTRAL", AccentGold.copy(alpha = 0.15f), AccentGold)
    else -> Triple("N/A", Color.Transparent, TextMuted)
  }

  val hasOptional = optionalColumns.isNotEmpty() && horizontalScrollState != null

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .then(if (hasOptional) Modifier.horizontalScroll(horizontalScrollState!!) else Modifier)
      .background(if (isEven) SurfaceVariantDark.copy(alpha = 0.45f) else Color.Transparent)
      .clickable { onClick() }
      .padding(horizontal = 6.dp, vertical = 7.dp)
      .testTag("native_stock_row_${stock.symbol}"),
    verticalAlignment = Alignment.CenterVertically
  ) {
    // 1. Symbol
    Text(
      text = stock.symbol,
      color = AccentCyan,
      fontSize = 10.5.sp,
      fontWeight = FontWeight.ExtraBold,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = if (hasOptional) Modifier.width(74.dp) else Modifier.weight(0.19f)
    )

    // 2. P%
    Box(
      modifier = if (hasOptional) Modifier.width(52.dp) else Modifier.weight(0.14f),
      contentAlignment = Alignment.CenterEnd
    ) {
      Box(
        modifier = Modifier
          .clip(RoundedCornerShape(4.dp))
          .background(if (pPos) BullishGreenDim else BearishRedDim)
          .padding(horizontal = 4.dp, vertical = 2.dp)
      ) {
        Text(
          text = String.format(Locale.US, "%+.1f%%", stock.changePercent),
          color = if (pPos) BullishGreen else BearishRed,
          fontSize = 9.sp,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          softWrap = false
        )
      }
    }

    // 3. V%
    Text(
      text = if (volChg != null) String.format(Locale.US, "%+.0f%%", volChg) else "N/A",
      color = when {
        volChg == null -> TextMuted
        volChg >= 0.0 -> AccentCyan
        else -> BearishRed
      },
      fontSize = 9.sp,
      fontWeight = FontWeight.Bold,
      textAlign = TextAlign.End,
      maxLines = 1,
      softWrap = false,
      modifier = if (hasOptional) Modifier.width(48.dp) else Modifier.weight(0.13f)
    )

    // 4. H% (Down from 52W High)
    Text(
      text = if (hPct != null) String.format(Locale.US, "%.1f%%", hPct) else "N/A",
      color = when {
        hPct == null -> TextMuted
        hPct >= -5.0 -> BullishGreen
        hPct >= -20.0 -> AccentGold
        else -> BearishRed
      },
      fontSize = 9.sp,
      fontWeight = FontWeight.Bold,
      textAlign = TextAlign.End,
      maxLines = 1,
      softWrap = false,
      modifier = if (hasOptional) Modifier.width(46.dp) else Modifier.weight(0.12f)
    )

    // 5. L% (Up from 52W Low)
    Text(
      text = if (lPct != null) String.format(Locale.US, "%+.1f%%", lPct) else "N/A",
      color = when {
        lPct == null -> TextMuted
        lPct >= 0.0 -> AccentCyan
        else -> BearishRed
      },
      fontSize = 9.sp,
      fontWeight = FontWeight.Bold,
      textAlign = TextAlign.End,
      maxLines = 1,
      softWrap = false,
      modifier = if (hasOptional) Modifier.width(48.dp) else Modifier.weight(0.12f)
    )

    // 6. TS
    Box(
      modifier = if (hasOptional) Modifier.width(54.dp) else Modifier.weight(0.14f),
      contentAlignment = Alignment.Center
    ) {
      Box(
        modifier = Modifier
          .clip(RoundedCornerShape(4.dp))
          .background(tsBg)
          .padding(horizontal = 4.dp, vertical = 2.dp)
      ) {
        Text(
          text = tsLabel,
          color = tsFg,
          fontSize = 8.sp,
          fontWeight = FontWeight.ExtraBold,
          maxLines = 1,
          softWrap = false
        )
      }
    }

    // 7. FS
    Box(
      modifier = if (hasOptional) Modifier.width(60.dp) else Modifier.weight(0.16f),
      contentAlignment = Alignment.Center
    ) {
      if (!fs.verified || fs.score == null) {
        Text("N/A", color = TextMuted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
      } else {
        val (fsBg, fsFg) = when (fs.rating) {
          "Strong" -> BullishGreenDim to BullishGreen
          "Good" -> AccentCyan.copy(alpha = 0.14f) to AccentCyan
          "Average" -> AccentGold.copy(alpha = 0.14f) to AccentGold
          else -> BearishRedDim to BearishRed
        }
        Column(
          modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(fsBg)
            .border(0.6.dp, fsFg.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.5.dp),
          horizontalAlignment = Alignment.CenterHorizontally
        ) {
          Text(
            text = "${fs.score}/16",
            color = fsFg,
            fontSize = 9.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 10.sp
          )
          val pctInt = fs.pct?.roundToInt() ?: ((fs.score / 16.0) * 100.0).roundToInt()
          Text(
            text = "${fs.rating.uppercase(Locale.US).take(4)} $pctInt%",
            color = fsFg,
            fontSize = 7.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 8.sp
          )
        }
      }
    }

    // Optional User-Enabled Columns (strictly appended after default 7 columns when opted in)
    if (hasOptional) {
      optionalColumns.forEach { opt ->
        val cellText = when (opt) {
          AtlasOptionalColumns.LTP -> if (stock.price > 0.0) String.format(Locale.US, "₹%.1f", stock.price) else "N/A"
          AtlasOptionalColumns.RSI -> String.format(Locale.US, "%.1f", stock.rsi)
          AtlasOptionalColumns.VWAP -> if (stock.vwap > 0.0) String.format(Locale.US, "%.1f", stock.vwap) else "N/A"
          AtlasOptionalColumns.RVOL -> String.format(Locale.US, "%.2fx", stock.rVol)
          AtlasOptionalColumns.OHLC -> computeOhlcAvg(stock).let { if (it > 0.0) String.format(Locale.US, "%.1f", it) else "N/A" }
          else -> null
        }
        if (cellText != null) {
          Text(
            text = cellText,
            color = TextPrimary,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(56.dp)
          )
        }
      }
    }
  }
}

private fun optionalColMeta(colKey: String): Pair<String, NativeWebCol?> {
  return when (colKey) {
    AtlasOptionalColumns.LTP -> "LTP" to NativeWebCol.LTP
    AtlasOptionalColumns.RSI -> "RSI" to NativeWebCol.RSI
    AtlasOptionalColumns.VWAP -> "VWAP" to NativeWebCol.VWAP
    AtlasOptionalColumns.RVOL -> "RVol" to NativeWebCol.RVOL
    AtlasOptionalColumns.OHLC -> "OHLC" to NativeWebCol.OHLC
    else -> colKey to null
  }
}

private fun computeOhlcAvg(stock: Stock): Double {
  val o = if (stock.open > 0.0) stock.open else stock.prevClose
  val h = if (stock.dayHigh > 0.0) stock.dayHigh else stock.price
  val l = if (stock.dayLow > 0.0) stock.dayLow else stock.price
  val c = stock.price
  return if (c > 0.0) (o + h + l + c) / 4.0 else 0.0
}

private fun computeVolChgPct(stock: Stock): Double? {
  return when {
    stock.avgVolume > 0L && stock.volume > 0L ->
      ((stock.volume - stock.avgVolume).toDouble() / stock.avgVolume.toDouble()) * 100.0
    stock.rVol > 0.0 && stock.rVol != 1.0 ->
      (stock.rVol - 1.0) * 100.0
    else -> null
  }
}

private fun computeTsWeight(raw: String): Int {
  val u = raw.uppercase(Locale.US)
  return when {
    u.contains("STRONG BUY") -> 5
    u.contains("BUY") -> 4
    u.contains("NEUTRAL") -> 3
    u.contains("STRONG SELL") -> 1
    u.contains("SELL") -> 2
    else -> 0
  }
}

private fun resolveNativeFs(stock: Stock): NativeFsResolved {
  val effectiveFund = stock.fundamentals?.takeIf { it.isVerified }
    ?: FinancialFundamentalService.getCachedVerifiedFundamentals(stock.symbol)
  val breakdown = effectiveFund?.growthBreakdown.orEmpty()
  val computedScore = if (effectiveFund?.isVerified == true && breakdown.isNotEmpty()) {
    FinancialCalculationUtil.calculateSixteenPointGrowthScore(breakdown)
  } else {
    null
  }
  val isVerifiedFs = computedScore != null && !computedScore.isAllNa
  val fsScoreVal: Int? = when {
    isVerifiedFs -> computedScore!!.totalScore
    effectiveFund?.isVerified == true && (effectiveFund.overallScore ?: -1) in 0..16 -> effectiveFund.overallScore
    else -> null
  }
  if (fsScoreVal == null) {
    return NativeFsResolved(verified = false, score = null, pct = null, rating = "N/A")
  }
  val pctVal = if (isVerifiedFs) {
    computedScore!!.percentage
  } else {
    kotlin.math.round((fsScoreVal / 16.0) * 1000.0) / 10.0
  }
  val ratingVal = when {
    isVerifiedFs -> computedScore!!.rating
    pctVal >= 75.0 -> "Strong"
    pctVal >= 56.0 -> "Good"
    pctVal >= 37.5 -> "Average"
    else -> "Weak"
  }
  return NativeFsResolved(verified = true, score = fsScoreVal, pct = pctVal, rating = ratingVal)
}
