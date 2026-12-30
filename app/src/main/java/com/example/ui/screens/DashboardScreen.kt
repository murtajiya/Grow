package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import com.example.data.model.Stock
import com.example.ui.components.ChartinkLiveWebView
import com.example.ui.components.DashboardSwitchDialog
import com.example.ui.components.EditScreenerDialog
import com.example.ui.components.MarketTickerBar
import com.example.ui.components.MpCandlestickChartDialog
import com.example.ui.components.ScannerCard
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.BullishGreenDim
import com.example.ui.theme.OnPrimaryGreen
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.ThemeState
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.ChartinkViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
  viewModel: ChartinkViewModel,
  onNavigateToStock: (Stock) -> Unit,
  onNavigateToBuilder: () -> Unit,
  renderLiveWebInline: Boolean = false,
  onOpenGrowTab: (() -> Unit)? = null,
  onToggleTheme: (() -> Unit)? = null,
  modifier: Modifier = Modifier
) {
  val currentDashboard by viewModel.currentDashboard.collectAsStateWithLifecycle()
  val dashboards by viewModel.dashboards.collectAsStateWithLifecycle()
  val stocks by viewModel.stocks.collectAsStateWithLifecycle()
  val watchlistSymbols by viewModel.watchlistSymbols.collectAsStateWithLifecycle()
  val filteredScanners by viewModel.filteredScanners.collectAsStateWithLifecycle()
  val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
  val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
  val isAutoRefresh by viewModel.isAutoRefresh.collectAsStateWithLifecycle()
  val refreshIntervalSec by viewModel.refreshIntervalSec.collectAsStateWithLifecycle()
  val refreshCountdown by viewModel.refreshCountdown.collectAsStateWithLifecycle()
  val isLiveWebViewMode by viewModel.isLiveWebViewMode.collectAsStateWithLifecycle()
  val lastUpdated by viewModel.lastUpdatedTime.collectAsStateWithLifecycle()
  val liveSyncStatus by viewModel.liveSyncStatus.collectAsStateWithLifecycle()
  val isRefreshUpdating by viewModel.isRefreshUpdating.collectAsStateWithLifecycle()

  val mpCandleStock by viewModel.showMpCandleChartForStock.collectAsStateWithLifecycle()
  val candles by viewModel.candles.collectAsStateWithLifecycle()
  val isLoadingCandles by viewModel.isLoadingCandles.collectAsStateWithLifecycle()
  val candlesError by viewModel.candlesError.collectAsStateWithLifecycle()
  val marketIndices by viewModel.marketIndices.collectAsStateWithLifecycle()
  val selectedTimeframe by viewModel.selectedTimeframe.collectAsStateWithLifecycle()
  val editingScanner by viewModel.editingScanner.collectAsStateWithLifecycle()
  val defaultScreenerId by viewModel.defaultScreenerId.collectAsStateWithLifecycle()

  var showSwitchDialog by remember { mutableStateOf(false) }
  var showProBuilderDialog by remember { mutableStateOf(false) }
  val screenerClauses by viewModel.screenerClauses.collectAsStateWithLifecycle()
  val customScanResults by viewModel.customScanResults.collectAsStateWithLifecycle()
  val matchAllClauses by viewModel.matchAllClauses.collectAsStateWithLifecycle()
  val isScanningNetwork by viewModel.isScanningNetwork.collectAsStateWithLifecycle()

  val stocksMap = remember(stocks) {
    stocks.associateBy { it.symbol }
  }

  val categories = listOf("All", "Intraday", "Breakout", "Momentum", "Swing", "Bearish", "Custom Pro")
  val proIntervals = listOf(5, 10, 15, 30, 60)

  if (showSwitchDialog) {
    DashboardSwitchDialog(
      dashboards = dashboards,
      currentDashboardId = currentDashboard?.id ?: "488230",
      onSelectDashboard = { id -> viewModel.switchDashboard(id) },
      onDismiss = { showSwitchDialog = false }
    )
  }

  // Edit Screener Dialog per Feature 1
  if (editingScanner != null) {
    EditScreenerDialog(
      scanner = editingScanner!!,
      isCurrentlyDefault = (editingScanner!!.id == defaultScreenerId) || editingScanner!!.isDefault,
      onDismiss = { viewModel.closeEditScanner() },
      onSave = { updatedScanner, setAsDefault ->
        viewModel.saveEditedScanner(updatedScanner, setAsDefault)
      }
    )
  }

  if (showProBuilderDialog) {
    androidx.compose.material3.AlertDialog(
      onDismissRequest = { showProBuilderDialog = false },
      title = { Text("Pro Screener Quick Scan") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            androidx.compose.material3.FilterChip(
              selected = matchAllClauses,
              onClick = { viewModel.setMatchAll(true) },
              label = { Text("Match ALL (AND)") }
            )
            androidx.compose.material3.FilterChip(
              selected = !matchAllClauses,
              onClick = { viewModel.setMatchAll(false) },
              label = { Text("Match ANY (OR)") }
            )
          }
          Text(
            text = "${screenerClauses.size} active clause(s) • ${customScanResults.size} matched stocks",
            color = TextSecondary,
            fontSize = 11.sp
          )
          if (isScanningNetwork) {
            Text("Scanning live NSE feed...", color = AccentCyan, fontSize = 11.sp)
          }
          customScanResults.take(8).forEach { st ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(SurfaceVariantDark)
                .clickable {
                  showProBuilderDialog = false
                  onNavigateToStock(st)
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(st.symbol, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
              Text(
                text = "₹${String.format(java.util.Locale.US, "%.2f", st.price)} (${if (st.changePercent >= 0) "+" else ""}${String.format(java.util.Locale.US, "%.2f", st.changePercent)}%)",
                color = if (st.changePercent >= 0) BullishGreen else com.example.ui.theme.BearishRed,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
              )
            }
          }
        }
      },
      confirmButton = {
        androidx.compose.material3.Button(onClick = {
          if (screenerClauses.isEmpty()) viewModel.addScreenerClause() else viewModel.runCustomScan()
        }) {
          Text(if (screenerClauses.isEmpty()) "Add Clause & Scan" else "Run Live Scan")
        }
      },
      dismissButton = {
        androidx.compose.material3.TextButton(onClick = { showProBuilderDialog = false }) {
          Text("Close")
        }
      }
    )
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = BackgroundDark,
    topBar = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .background(SurfaceDark)
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
              .weight(1f)
              .clickable { showSwitchDialog = true }
              .padding(vertical = 2.dp)
          ) {
            Box(
              modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(BullishGreen)
            )
            Text(
              text = "Chartink",
              color = TextPrimary,
              fontSize = 12.5.sp,
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              softWrap = false
            )
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(3.dp))
                .background(BullishGreenDim)
                .padding(horizontal = 3.5.dp, vertical = 1.dp)
            ) {
              Text(
                text = "PRO",
                color = BullishGreen,
                fontSize = 7.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false
              )
            }
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(3.dp))
                .background(AccentGold.copy(alpha = 0.2f))
                .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
              Text(
                text = "#${currentDashboard?.id ?: "488230"}",
                color = AccentGold,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
              )
            }
            Icon(
              imageVector = Icons.Default.KeyboardArrowDown,
              contentDescription = "Switch Dashboard",
              tint = TextSecondary,
              modifier = Modifier.size(14.dp)
            )
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            AutoRefreshCountdownBadge(viewModel = viewModel)

            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(SurfaceVariantDark)
                .clickable {
                  if (onToggleTheme != null) onToggleTheme() else ThemeState.toggleTheme()
                }
                .padding(5.dp)
                .testTag("app_theme_toggle_btn"),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = if (ThemeState.isDayMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                contentDescription = if (ThemeState.isDayMode) "Switch to Dark Mode" else "Switch to Day Mode",
                tint = AccentGold,
                modifier = Modifier.size(14.dp)
              )
            }

            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(SurfaceVariantDark)
                .clickable { viewModel.openWatchlistScreen() }
                .padding(5.dp)
                .testTag("open_watchlist_btn"),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Default.Star,
                contentDescription = "Open Watchlist",
                tint = AccentGold,
                modifier = Modifier.size(14.dp)
              )
            }

            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(SurfaceVariantDark)
                .clickable { viewModel.manualRefresh() }
                .padding(5.dp)
                .testTag("manual_refresh_btn"),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = "Refresh",
                tint = AccentCyan,
                modifier = Modifier.size(14.dp)
              )
            }
          }
        }
        HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorder)
      }
    }
  ) { paddingValues ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(paddingValues)
    ) {
      // Live market indices ticker bar
      MarketTickerBar(indices = marketIndices)

      // Compact Mode Switcher: Pro Terminal vs Exact WebView
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(SurfaceDark)
          .padding(horizontal = 8.dp, vertical = 2.5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(SurfaceVariantDark)
            .border(0.8.dp, SurfaceBorder, RoundedCornerShape(6.dp))
            .padding(2.dp),
          horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
          Row(
            modifier = Modifier
              .weight(1f)
              .clip(RoundedCornerShape(5.dp))
              .background(if (!isLiveWebViewMode) BullishGreen else Color.Transparent)
              .clickable { viewModel.setLiveWebViewMode(false) }
              .padding(horizontal = 6.dp, vertical = 4.dp)
              .testTag("mode_pro_native_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
          ) {
            Icon(
              imageVector = Icons.Default.TableChart,
              contentDescription = null,
              tint = if (!isLiveWebViewMode) OnPrimaryGreen else TextSecondary,
              modifier = Modifier.size(11.dp)
            )
            Text(
              text = "Pro Terminal",
              color = if (!isLiveWebViewMode) OnPrimaryGreen else TextSecondary,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              softWrap = false
            )
          }

          Row(
            modifier = Modifier
              .weight(1f)
              .clip(RoundedCornerShape(5.dp))
              .background(if (isLiveWebViewMode) AccentCyan else Color.Transparent)
              .clickable { viewModel.setLiveWebViewMode(true) }
              .padding(horizontal = 6.dp, vertical = 4.dp)
              .testTag("mode_live_webview_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
          ) {
            Icon(
              imageVector = Icons.Default.Language,
              contentDescription = null,
              tint = if (isLiveWebViewMode) OnPrimaryGreen else TextSecondary,
              modifier = Modifier.size(11.dp)
            )
            Text(
              text = "Exact Web (#${currentDashboard?.id ?: "488230"})",
              color = if (isLiveWebViewMode) OnPrimaryGreen else TextSecondary,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              softWrap = false
            )
          }

          if (onOpenGrowTab != null) {
            Row(
              modifier = Modifier
                .weight(0.72f)
                .clip(RoundedCornerShape(5.dp))
                .background(BullishGreenDim)
                .clickable { onOpenGrowTab() }
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .testTag("mode_grow_tab_btn"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)
            ) {
              Icon(
                imageVector = Icons.Default.TrendingUp,
                contentDescription = "Open STOCKPULSE Screener & Portfolio",
                tint = BullishGreen,
                modifier = Modifier.size(11.dp)
              )
              Text(
                text = "StockPulse",
                color = BullishGreen,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false
              )
            }
          }
        }
      }

      if (isLiveWebViewMode && renderLiveWebInline) {
        val activeDash = currentDashboard ?: dashboards.firstOrNull()
        if (activeDash != null) {
          ChartinkLiveWebView(
            dashboard = activeDash,
            stocks = stocks,
            isProAutoRefresh = isAutoRefresh,
            refreshIntervalSec = refreshIntervalSec,
            onScrapedLiveStocks = { dtos -> viewModel.onWebViewScrapedStocks(dtos) },
            onRequestBatchQuotes = { symbolsJson, onResultJson ->
              viewModel.requestBatchTableQuotes(symbolsJson, onResultJson)
            },
            onStockClicked = { symbol ->
              val found = stocksMap[symbol.uppercase()]
              if (found != null) onNavigateToStock(found) else viewModel.selectStockBySymbol(symbol)
            },
            modifier = Modifier.fillMaxSize()
          )
        }
      } else {
        // Pro Native Terminal Mode with Pull-To-Refresh
        PullToRefreshBox(
          isRefreshing = isRefreshUpdating,
          onRefresh = { viewModel.triggerAutoRefreshTick(isManual = true) },
          modifier = Modifier
            .fillMaxSize()
            .testTag("dashboard_pull_to_refresh")
        ) {
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            item { Spacer(modifier = Modifier.height(1.dp)) }

          // Quick Dashboard Selector Strip (#488230 | #497169 | #512890)
          item {
            LazyRow(
              modifier = Modifier.padding(horizontal = 8.dp),
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              items(dashboards) { dash ->
                val isCurrent = dash.id == currentDashboard?.id
                Row(
                  modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isCurrent) AccentCyan.copy(alpha = 0.18f) else SurfaceDark)
                    .border(
                      1.dp,
                      if (isCurrent) AccentCyan else SurfaceBorder,
                      RoundedCornerShape(8.dp)
                    )
                    .clickable { viewModel.switchDashboard(dash.id) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  Text(
                    text = "#${dash.id}",
                    color = if (isCurrent) AccentCyan else AccentGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                  )
                  Text(
                    text = dash.title.substringBefore(" (#"),
                    color = if (isCurrent) TextPrimary else TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                  )
                }
              }
            }
          }

          // Dashboard Hero Card (#488230 Summary)
          item {
            Card(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = SurfaceDark),
              border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceBorder)
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(14.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Row(
                    modifier = Modifier
                      .weight(1f)
                      .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                  ) {
                    Box(
                      modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(SurfaceVariantDark)
                        .border(1.dp, SurfaceBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                      Text(
                        text = "DASHBOARD #${currentDashboard?.id ?: "488230"}",
                        color = AccentCyan,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                      )
                    }

                    Box(
                      modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(BullishGreenDim)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                      Text(
                        text = lastUpdated,
                        color = BullishGreen,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                      )
                    }
                  }

                  Row(
                    modifier = Modifier
                      .clip(RoundedCornerShape(8.dp))
                      .background(SurfaceElevated)
                      .clickable { showSwitchDialog = true }
                      .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                  ) {
                    Icon(
                      imageVector = Icons.Default.SwapHoriz,
                      contentDescription = null,
                      tint = AccentGold,
                      modifier = Modifier.size(14.dp)
                    )
                    Text(
                      text = "Load URL",
                      color = AccentGold,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold
                    )
                  }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                  text = liveSyncStatus,
                  color = AccentGold,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.SemiBold
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                  text = currentDashboard?.description
                    ?: "Exact Chartink Dashboard #488230 with Realtime Pro multi-timeframe scanners.",
                  color = TextSecondary,
                  fontSize = 11.sp,
                  lineHeight = 15.sp
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Metric pills + Manual Screener CTA
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Box(
                    modifier = Modifier
                      .weight(1f)
                      .clip(RoundedCornerShape(8.dp))
                      .background(SurfaceElevated)
                      .padding(9.dp)
                  ) {
                    Column {
                      Text(text = "WIDGETS", color = TextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                      Text(
                        text = "${currentDashboard?.scanners?.size ?: 8} Pro Scans",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                      )
                    }
                  }

                  Box(
                    modifier = Modifier
                      .weight(1f)
                      .clip(RoundedCornerShape(8.dp))
                      .background(SurfaceElevated)
                      .padding(9.dp)
                  ) {
                    Column {
                      Text(text = "REFRESH", color = TextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                      Text(
                        text = "Every ${refreshIntervalSec}s",
                        color = BullishGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                      )
                    }
                  }

                  Box(
                    modifier = Modifier
                      .weight(1.2f)
                      .clip(RoundedCornerShape(8.dp))
                      .background(BullishGreen)
                      .clickable {
                        onNavigateToBuilder()
                        showProBuilderDialog = true
                      }
                      .padding(vertical = 11.dp, horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                  ) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                      Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = OnPrimaryGreen,
                        modifier = Modifier.size(15.dp)
                      )
                      Text(
                        text = "Pro Screener",
                        color = OnPrimaryGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                      )
                    }
                  }
                }
              }
            }
          }

          // Compact Search field
          item {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceDark)
                .border(1.dp, SurfaceBorder, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp),
              contentAlignment = Alignment.CenterStart
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
              ) {
                Icon(
                  Icons.Default.Search,
                  contentDescription = "Search",
                  tint = TextSecondary,
                  modifier = Modifier.size(14.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                  if (searchQuery.isEmpty()) {
                    Text(
                      text = "Search #${currentDashboard?.id ?: "488230"} widgets, symbol, or clause...",
                      fontSize = 11.sp,
                      color = TextMuted,
                      maxLines = 1,
                      overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                  }
                  BasicTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    singleLine = true,
                    textStyle = TextStyle(
                      color = TextPrimary,
                      fontSize = 11.5.sp,
                      fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(AccentCyan),
                    modifier = Modifier
                      .fillMaxWidth()
                      .testTag("search_scanner_field")
                  )
                }
              }
            }
          }

          // Chartink Premium Atlas Live Streaming Control Bar
          item {
            AtlasPremiumRealtimeBanner(viewModel = viewModel)
          }

          // Category Filter Chips
          item {
            LazyRow(
              modifier = Modifier.padding(horizontal = 14.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              items(categories) { category ->
                val isSelected = selectedCategory == category

                Box(
                  modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) BullishGreen else SurfaceDark)
                    .border(
                      width = 1.dp,
                      color = if (isSelected) BullishGreen else SurfaceBorder,
                      shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { viewModel.setSelectedCategory(category) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                  Text(
                    text = category,
                    color = if (isSelected) OnPrimaryGreen else TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                  )
                }
              }
            }
          }

          // Scanner cards list
          if (filteredScanners.isEmpty()) {
            item {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(32.dp),
                contentAlignment = Alignment.Center
              ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Text(text = "No scanners match your criteria", color = TextSecondary, fontSize = 14.sp)
                  Spacer(modifier = Modifier.height(4.dp))
                  Text(text = "Try clearing search or choosing another category", color = TextMuted, fontSize = 12.sp)
                }
              }
            }
          } else {
            items(filteredScanners, key = { it.id }) { scanner ->
              Box(modifier = Modifier.padding(horizontal = 8.dp)) {
                ScannerCard(
                  scanner = scanner,
                  stocksMap = stocksMap,
                  watchlistSymbols = watchlistSymbols,
                  isDefault = (scanner.id == defaultScreenerId) || scanner.isDefault,
                  onToggleWatchlist = { sym -> viewModel.toggleWatchlist(sym) },
                  onStockClick = { stock -> onNavigateToStock(stock) },
                  onOpenChart = { stock -> onNavigateToStock(stock) },
                  onOpenTradingView = { stock -> onNavigateToStock(stock) },
                  onEditScanner = { sc -> viewModel.openEditScanner(sc) },
                  onSetDefaultScanner = { id -> viewModel.setDefaultScreener(id) }
                )
              }
            }
          }

          item {
            Spacer(modifier = Modifier.height(24.dp))
          }
        }
      }
    }
  }
}

  // Quick MP Candlestick Visualization Modal for Scanner-selected Stocks
  mpCandleStock?.let { stock ->
    MpCandlestickChartDialog(
      stock = stock,
      candles = candles,
      selectedTimeframe = selectedTimeframe,
      isLoading = isLoadingCandles,
      errorMessage = candlesError,
      onTimeframeChange = { tf -> viewModel.setTimeframe(tf) },
      onDismiss = { viewModel.closeMpCandleDialog() },
      onOpenFullDetail = { st ->
        viewModel.closeMpCandleDialog()
        onNavigateToStock(st)
      }
    )
  }
}

/**
 * Isolated countdown badge to prevent 1-second ticks from recomposing the entire DashboardScreen
 */
@Composable
private fun AutoRefreshCountdownBadge(viewModel: ChartinkViewModel) {
  val isAutoRefresh by viewModel.isAutoRefresh.collectAsStateWithLifecycle()
  val countdown by viewModel.refreshCountdown.collectAsStateWithLifecycle()

  Box(
    modifier = Modifier
      .clip(RoundedCornerShape(8.dp))
      .background(if (isAutoRefresh) BullishGreenDim else SurfaceElevated)
      .clickable { viewModel.toggleAutoRefresh() }
      .padding(horizontal = 8.dp, vertical = 5.dp)
      .testTag("auto_refresh_toggle")
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
      Icon(
        imageVector = Icons.Default.Bolt,
        contentDescription = "Pro Auto Refresh",
        tint = if (isAutoRefresh) BullishGreen else TextMuted,
        modifier = Modifier.size(14.dp)
      )
      Text(
        text = if (isAutoRefresh) "${countdown}s" else "OFF",
        color = if (isAutoRefresh) BullishGreen else TextMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold
      )
    }
  }
}

/**
 * Premium Atlas Real-Time Auto-Refresh Control Ribbon
 */
@Composable
private fun AtlasPremiumRealtimeBanner(viewModel: ChartinkViewModel) {
  val currentDashboard by viewModel.currentDashboard.collectAsStateWithLifecycle()
  val isAutoRefresh by viewModel.isAutoRefresh.collectAsStateWithLifecycle()
  val refreshIntervalSec by viewModel.refreshIntervalSec.collectAsStateWithLifecycle()
  val isRefreshUpdating by viewModel.isRefreshUpdating.collectAsStateWithLifecycle()
  val lastUpdated by viewModel.lastUpdatedTime.collectAsStateWithLifecycle()
  val proIntervals = listOf(5, 10, 15, 30, 60)

  Card(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 14.dp),
    shape = RoundedCornerShape(12.dp),
    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
    border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceBorder)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(10.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.weight(1f)
        ) {
          Box(
            modifier = Modifier
              .size(8.dp)
              .clip(CircleShape)
              .background(if (isAutoRefresh) BullishGreen else TextMuted)
          )
          Text(
            text = "NSE/BSE EXCHANGE SYNC",
            color = AccentGold,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.4.sp,
            maxLines = 1,
            softWrap = false
          )
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(4.dp))
              .background(BullishGreenDim)
              .padding(horizontal = 5.dp, vertical = 1.dp)
          ) {
            Text(
              text = if (isRefreshUpdating) "FETCHING..." else "LIVE",
              color = BullishGreen,
              fontSize = 8.5.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              softWrap = false
            )
          }
        }

        // Instant Manual Live Refresh
        Row(
          modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(SurfaceVariantDark)
            .border(0.8.dp, AccentCyan.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .clickable { viewModel.manualAtlasBatchSync() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("atlas_manual_sync_btn"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          Icon(
            imageVector = Icons.Default.Refresh,
            contentDescription = "Sync",
            tint = AccentCyan,
            modifier = Modifier.size(12.dp)
          )
          Text(
            text = "Sync Now",
            color = AccentCyan,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
          )
        }
      }

      Spacer(modifier = Modifier.height(6.dp))

      // Interval speed options + sync telemetry description
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          modifier = Modifier
            .weight(1f)
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = "Interval:",
            color = TextMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
          )
          proIntervals.forEach { sec ->
            val isSel = refreshIntervalSec == sec
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(if (isSel) AccentGold else SurfaceElevated)
                .clickable {
                  viewModel.setRefreshIntervalSec(sec)
                }
                .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
              Text(
                text = "${sec}s",
                color = if (isSel) OnPrimaryGreen else TextSecondary,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
              )
            }
          }
        }

        Spacer(modifier = Modifier.width(6.dp))

        Text(
          text = if (isAutoRefresh) "Auto: ON" else "Auto: OFF",
          color = if (isAutoRefresh) BullishGreen else TextMuted,
          fontSize = 9.5.sp,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          softWrap = false
        )
      }

      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = lastUpdated,
        color = BullishGreen,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
      )
    }
  }
}
