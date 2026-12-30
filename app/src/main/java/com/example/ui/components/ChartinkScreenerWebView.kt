package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.example.data.model.Dashboard
import com.example.data.model.Scanner
import com.example.data.model.ScannerCustomVersion
import com.example.data.model.Stock
import com.example.data.repository.StockRepository
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.AccentPurple
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.OnPrimaryGreen
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.ActualMarketDataStatus
import com.example.util.DashboardRefreshState
import com.example.util.MarketDataTelemetry
import com.example.util.MarketHoursUtil
import com.example.util.WebViewRecoveryAction
import com.example.util.WebViewStabilityHelper
import com.example.util.WebViewSurface
import com.example.util.rememberConnectivityState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class MainShellTab(val label: String) {
  ATLAS("ATLAS"),
  GROW("GROW"),
  PORTFOLIO("PORTFOLIO"),
  WATCHLIST("WATCHLIST")
}

private const val CHARTINK_PUBLIC_SCREENER_URL = "https://chartink.com/screener"
private const val CHARTINK_ATLAS_DASHBOARD_URL = "https://chartink.com/dashboard/488230"
private const val CHARTINK_LOGIN_URL = "https://chartink.com/login"


@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ChartinkScreenerWebView(
  lastUpdatedText: String,
  refreshCountdownSec: Int,
  refreshIntervalSec: Int,
  isMarketOpen: Boolean = MarketHoursUtil.isIndianMarketOpen(),
  marketDataTelemetry: MarketDataTelemetry = MarketDataTelemetry(),
  webRefreshTriggerCount: Int = 0,
  isRefreshUpdating: Boolean = false,
  refreshWarning: String? = null,
  lastSelectedSymbol: String = "RELIANCE",
  dashboards: List<Dashboard> = emptyList(),
  stocks: List<Stock> = emptyList(),
  isAtlasDashboardLiveSynced: Boolean = false,
  onAtlasHtmlLoaded: (String) -> Unit = {},
  onAtlasDomWidgetsExtracted: (String) -> Unit = {},
  savedScannerVersions: Map<String, List<ScannerCustomVersion>> = emptyMap(),
  onSaveCustomizedScanner: ((Scanner, Boolean) -> Unit)? = null,
  onSaveScannerVersion: ((Scanner, String) -> Unit)? = null,
  onRestoreScannerVersion: ((scannerId: String, versionId: String) -> Unit)? = null,
  onDeleteScannerVersion: ((scannerId: String, versionId: String) -> Unit)? = null,
  onRestoreDefaultScanner: ((scannerId: String) -> Unit)? = null,
  onGetBaselineScanner: (scannerId: String) -> Scanner? = { null },
  onTradingViewClicked: () -> Unit = {},
  onRefreshTriggered: () -> Unit,
  onSelectRefreshInterval: ((Int) -> Unit)? = null,
  onWebDataTelemetryReported: (isDelayed: Boolean, exchangeTime: String, provider: String, banner: String?, failed: Boolean) -> Unit = { _, _, _, _, _ -> },
  onRequestBatchQuotes: (symbolsJson: String, onResultJson: (String) -> Unit) -> Unit = { _, _ -> },
  onStockClicked: (symbol: String, name: String, priceStr: String, perChgStr: String, volumeStr: String, extraIndicatorsJson: String) -> Unit,
  onLogOutRequested: () -> Unit = {},
  onOpenNativeDashboard: () -> Unit = {},
  onOpenWatchlist: () -> Unit = {},
  isCloudUserSignedIn: Boolean = false,
  onOpenCloudAccount: () -> Unit = {},
  isCloudSynced: Boolean = false,
  cloudSyncError: String? = null,
  isPlatformWebLoggedIn: Boolean = false,
  openGrowTabInitially: Boolean = false,
  onGrowTabVisibilityChanged: (Boolean) -> Unit = {},
  selectedTab: MainShellTab = if (openGrowTabInitially) MainShellTab.GROW else MainShellTab.ATLAS,
  onSelectTab: (MainShellTab) -> Unit = {},
  growTabContent: (@Composable (Modifier) -> Unit)? = null,
  portfolioTabContent: (@Composable (Modifier) -> Unit)? = null,
  watchlistTabContent: (@Composable (Modifier) -> Unit)? = null,
  modifier: Modifier = Modifier
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val scope = rememberCoroutineScope()
  val isOnline by rememberConnectivityState(context)

  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var swipeRefreshLayoutRef by remember { mutableStateOf<SwipeRefreshLayout?>(null) }
  var canGoBack by remember { mutableStateOf(false) }
  var canGoForward by remember { mutableStateOf(false) }
  var currentUrl by remember { mutableStateOf(CHARTINK_ATLAS_DASHBOARD_URL) }
  // Open the actual Chartink dashboard on real devices; use crash-safe native engine in emulators or after recovery budget exhaustion.
  var useNativeEngine by remember {
    mutableStateOf(WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.CHARTINK_SCREENER))
  }
  var isLoading by remember { mutableStateOf(false) }
  var loadProgress by remember { mutableIntStateOf(15) }
  var hasLoadError by remember {
    mutableStateOf(WebViewStabilityHelper.isSurfaceStopped(WebViewSurface.CHARTINK_SCREENER))
  }
  var errorMessage by remember { mutableStateOf("") }
  var showLogoutConfirmDialog by remember { mutableStateOf(false) }
  var isAppInForeground by remember { mutableStateOf(true) }
  var isUserLoggedIn by remember { mutableStateOf(false) }
  var isRefreshInProgress by remember { mutableStateOf(false) }
  var isTelemetryPopoverExpanded by remember { mutableStateOf(false) }
  var activeTab by remember { mutableStateOf(selectedTab) }
  LaunchedEffect(selectedTab) {
    activeTab = selectedTab
  }
  LaunchedEffect(openGrowTabInitially) {
    if (openGrowTabInitially) {
      activeTab = MainShellTab.GROW
    }
  }
  LaunchedEffect(activeTab) {
    onGrowTabVisibilityChanged(activeTab != MainShellTab.ATLAS)
  }
  val isNonAtlasTab = activeTab != MainShellTab.ATLAS
  var wasOnlinePreviously by remember { mutableStateOf(isOnline) }
  var webViewRecreationKey by remember { mutableIntStateOf(0) }
  var pendingCrashRecoveryNonce by remember { mutableIntStateOf(0) }
  var useLightweightFallback by remember {
    mutableStateOf(
      WebViewStabilityHelper.shouldUseLightweightFallback(WebViewSurface.CHARTINK_SCREENER)
    )
  }
  var isPendingCrashRecovery by remember { mutableStateOf(false) }

  BackHandler(enabled = activeTab != MainShellTab.ATLAS || canGoBack) {
    if (activeTab != MainShellTab.ATLAS) {
      activeTab = MainShellTab.ATLAS
      onSelectTab(MainShellTab.ATLAS)
    } else if (!WebViewStabilityHelper.isWebViewDestroyed(webViewRef) && webViewRef?.canGoBack() == true) {
      webViewRef?.goBack()
    }
  }

  // Fallback repository instance only if dashboards/stocks were not passed
  val fallbackRepo = remember {
    if (dashboards.isEmpty() || stocks.isEmpty()) StockRepository() else null
  }
  val effectiveDashboards = if (dashboards.isNotEmpty()) dashboards else (fallbackRepo?.dashboards?.value ?: emptyList())
  val effectiveStocks = if (stocks.isNotEmpty()) stocks else (fallbackRepo?.stocks?.value ?: emptyList())
  var editingWebScannerId by remember { mutableStateOf<String?>(null) }
  var fallbackCustomizationNonce by remember { mutableIntStateOf(0) }

  fun buildFallbackChartinkHtml(@Suppress("UNUSED_PARAMETER") targetUrl: String): String {
    val baseDashboard = effectiveDashboards.find { it.id == "488230" }
      ?: effectiveDashboards.firstOrNull()
    if (baseDashboard == null) {
      val bg = if (com.example.ui.theme.ThemeState.isDayMode) "#F8FAFC" else "#090E1A"
      val fg = if (com.example.ui.theme.ThemeState.isDayMode) "#0F172A" else "#F1F5F9"
      return """
        <!DOCTYPE html><html><head><meta charset="utf-8"></head>
        <body style="background:$bg;color:$fg;padding:16px;">Atlas #488230 Ready</body></html>
      """.trimIndent()
    }
    return ChartinkWebEngineHtml.buildExactDashboardWebHtml(
      dashboard = baseDashboard,
      stocks = effectiveStocks,
      desktopGridMode = false,
      refreshIntervalSec = refreshIntervalSec.coerceIn(60, 180)
    )
  }

  // No custom scripts are injected into the original Chartink website.

  // Dynamically adjust WebView cache mode based on connectivity state
  LaunchedEffect(isOnline) {
    val activeWv = webViewRef
    if (!useNativeEngine && !WebViewStabilityHelper.isWebViewDestroyed(activeWv)) {
      activeWv?.settings?.cacheMode = if (isOnline) {
        WebSettings.LOAD_DEFAULT
      } else {
        WebSettings.LOAD_CACHE_ELSE_NETWORK
      }
      if (isOnline && hasLoadError && !WebViewStabilityHelper.isSurfaceStopped(WebViewSurface.CHARTINK_SCREENER)) {
        hasLoadError = false
        activeWv?.reload()
      }
    }
  }

  // Handle hardware / gesture back button: navigate back inside WebView history, exit only at root
  // Lifecycle observer: pause timer when backgrounded, refresh on resume
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> {
          isAppInForeground = true
          if (!isNonAtlasTab && !useNativeEngine && !hasLoadError) {
            WebViewStabilityHelper.setPausedSafe(webViewRef, paused = false)
          }
          CookieManager.getInstance().flush()
          if (isPendingCrashRecovery) {
            isPendingCrashRecovery = false
            if (WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.CHARTINK_SCREENER)) {
              useNativeEngine = true
              hasLoadError = true
              isLoading = false
            } else {
              hasLoadError = false
              isLoading = true
              webViewRecreationKey++
            }
          }
        }
        Lifecycle.Event.ON_PAUSE -> {
          isAppInForeground = false
          WebViewStabilityHelper.setPausedSafe(webViewRef, paused = true, pauseJsTimers = true)
          CookieManager.getInstance().flush()
        }
        else -> {}
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      WebViewStabilityHelper.setPausedSafe(webViewRef, paused = false)
      WebViewStabilityHelper.destroyWebViewSafely(webViewRef)
      webViewRef = null
    }
  }

  // Official Chartink website mode:
  // Chartink Premium controls its own scan/chart refresh cadence. Do not invent a partial-refresh
  // JavaScript API or repeatedly fetch undocumented endpoints from the app.
  fun executeProRefresh(forceImmediate: Boolean = false, notifyViewModel: Boolean = forceImmediate) {
    if (useNativeEngine || hasLoadError) {
      isRefreshInProgress = false
      swipeRefreshLayoutRef?.isRefreshing = false
      if (forceImmediate || notifyViewModel) onRefreshTriggered()
      return
    }

    val wv = webViewRef
    if (wv == null || WebViewStabilityHelper.isWebViewDestroyed(wv)) return
    if (!isAppInForeground || isNonAtlasTab) return

    if (!isOnline) {
      isRefreshInProgress = false
      swipeRefreshLayoutRef?.isRefreshing = false
      onWebDataTelemetryReported(true, "", "Offline", null, true)
      return
    }

    // Automatic refresh is handled by Chartink itself, according to the signed-in account.
    // A user-requested refresh reloads the actual dashboard once.
    if (forceImmediate) {
      isRefreshInProgress = true
      swipeRefreshLayoutRef?.isRefreshing = true
      wv.reload()
      onRefreshTriggered()
    }
  }

  // Pause hidden Chartink WebView while Grow/Portfolio tab, native engine, or error screen is displayed
  LaunchedEffect(isNonAtlasTab, hasLoadError, useNativeEngine, isAppInForeground) {
    val shouldPause = isNonAtlasTab || hasLoadError || useNativeEngine || !isAppInForeground
    WebViewStabilityHelper.setPausedSafe(
      webViewRef,
      paused = shouldPause,
      pauseJsTimers = shouldPause
    )
  }

  // Lifecycle-safe delayed renderer recovery (automatically cancelled if Composable leaves composition)
  LaunchedEffect(pendingCrashRecoveryNonce) {
    if (pendingCrashRecoveryNonce > 0) {
      delay(900L)
      if (WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.CHARTINK_SCREENER)) {
        useNativeEngine = true
        hasLoadError = true
        isLoading = false
      } else if (isAppInForeground) {
        hasLoadError = false
        isLoading = true
        webViewRecreationKey++
      } else {
        isPendingCrashRecovery = true
      }
    }
  }

  // Coordinated Single Auto-Refresh Trigger driven strictly by ChartinkViewModel during open market hours
  LaunchedEffect(webRefreshTriggerCount) {
    if (webRefreshTriggerCount > 0 && isMarketOpen && isAppInForeground && !isNonAtlasTab && isOnline) {
      executeProRefresh(forceImmediate = false, notifyViewModel = false)
    }
  }

  // When connectivity recovers from Offline -> Online during open market hours, perform a single refresh
  LaunchedEffect(isOnline, isMarketOpen) {
    if (!wasOnlinePreviously && isOnline && isMarketOpen && isAppInForeground) {
      executeProRefresh(forceImmediate = false, notifyViewModel = true)
    }
    wasOnlinePreviously = isOnline
  }

  // Supported Chartink scope: Atlas Dashboard #488230 runs live NSE/BSE exchange quotes directly
  // without unsupported embedded Chartink web login/logout sessions.

  // Automatically synchronize WebView disk cache mode when device connectivity changes
  LaunchedEffect(isOnline) {
    webViewRef?.settings?.setCacheMode(
      if (isOnline) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK
    )
  }

  // Blank-Screen Watchdog for optional Live Web mode: if WebView fails to render meaningful DOM
  // content within 9s on another device, fall back smoothly to Native Compose Engine instead of a blank screen.
  LaunchedEffect(useNativeEngine, webViewRecreationKey) {
    if (!useNativeEngine && !hasLoadError) {
      delay(9_000L)
      val wv = webViewRef
      if (!useNativeEngine && !hasLoadError && wv != null && !WebViewStabilityHelper.isWebViewDestroyed(wv)) {
        WebViewStabilityHelper.evaluateJavascriptSafe(
          wv,
          "(function(){ try { var txt = (document.body && document.body.innerText) ? document.body.innerText.trim() : ''; var hasNodes = document.querySelectorAll('table, a, button, .card, .widget').length > 3; return (txt.length > 20 || hasNodes) ? 'OK' : 'BLANK'; } catch(e) { return 'BLANK'; } })()"
        ) { status ->
          if (status == null || status.contains("BLANK")) {
            useNativeEngine = true
            isLoading = false
            swipeRefreshLayoutRef?.isRefreshing = false
            executeProRefresh(forceImmediate = true, notifyViewModel = true)
          }
        }
      }
    }
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(BackgroundDark)
      .statusBarsPadding()
      .displayCutoutPadding()
  ) {
    // Extreme Compact Single-Row Upper Navigation & Status Bar
    val isLoginState = !isUserLoggedIn
    val activeTitle = when (activeTab) {
      MainShellTab.ATLAS -> "Atlas"
      MainShellTab.GROW -> "STOCKPULSE"
      MainShellTab.PORTFOLIO -> "Portfolio"
      MainShellTab.WATCHLIST -> "Watchlist"
    }

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .wrapContentHeight()
        .background(SurfaceDark)
        .border(width = 0.5.dp, color = SurfaceBorder)
        .padding(horizontal = 6.dp, vertical = 2.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        Box(
          modifier = Modifier
            .size(5.dp)
            .clip(CircleShape)
            .background(
              if (!isOnline) AccentGold
              else if (isLoading && !isNonAtlasTab) AccentCyan
              else BullishGreen
            )
        )
        Text(
          text = activeTitle,
          color = TextPrimary,
          fontSize = 9.5.sp,
          fontWeight = FontWeight.ExtraBold,
          maxLines = 1,
          softWrap = false
        )
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(if (isOnline) BullishGreen.copy(alpha = 0.14f) else AccentGold.copy(alpha = 0.2f))
            .padding(horizontal = 3.dp, vertical = 0.5.dp)
            .testTag("connectivity_status_badge")
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
          ) {
            Icon(
              imageVector = if (isOnline) Icons.Default.Wifi else Icons.Default.WifiOff,
              contentDescription = if (isOnline) "Online" else "Offline",
              tint = if (isOnline) BullishGreen else AccentGold,
              modifier = Modifier.size(7.dp)
            )
            Text(
              text = if (isOnline) "Online" else "Offline",
              color = if (isOnline) BullishGreen else AccentGold,
              fontSize = 7.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              softWrap = false
            )
          }
        }
        if (isMarketOpen && refreshIntervalSec > 0) {
          val countdownFraction = ((refreshIntervalSec - refreshCountdownSec).coerceAtLeast(0).toFloat() / refreshIntervalSec.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
              .clickable { isTelemetryPopoverExpanded = !isTelemetryPopoverExpanded }
              .testTag("refresh_countdown_indicator")
          ) {
            Box(
              modifier = Modifier.size(8.5.dp),
              contentAlignment = Alignment.Center
            ) {
              CircularProgressIndicator(
                progress = { countdownFraction },
                modifier = Modifier.fillMaxSize(),
                color = if (isRefreshUpdating) AccentCyan else if (isOnline) BullishGreen else AccentGold,
                trackColor = SurfaceElevated,
                strokeWidth = 1.4.dp
              )
            }
            Text(
              text = "${refreshCountdownSec}s",
              color = if (isRefreshUpdating) AccentCyan else if (isOnline) BullishGreen else AccentGold,
              fontSize = 7.5.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              softWrap = false
            )
          }
        } else {
          MarketStatusBadge(
            onClick = { isTelemetryPopoverExpanded = !isTelemetryPopoverExpanded },
            modifier = Modifier.testTag("refresh_countdown_indicator")
          )
        }
        DataHealthIndicator(
          dataTimestampMillis = if (!isMarketOpen) {
            System.currentTimeMillis() - 1_200_000L
          } else {
            marketDataTelemetry.dataTimestampMillis
          },
          exchangeTimeStr = marketDataTelemetry.exchangeDataTime,
          isProviderFlaggedDelayed = marketDataTelemetry.dataStatus == ActualMarketDataStatus.DELAYED,
          hasFetchFailed = marketDataTelemetry.dataStatus == ActualMarketDataStatus.STALE_DATA || !isOnline,
          showAgeSuffix = false,
          onClick = { isTelemetryPopoverExpanded = !isTelemetryPopoverExpanded }
        )
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        // Ultra-compact Login & Cloud Sync pill for Chartink Atlas only (Grow login removed)
        val isAtlasActive = selectedTab == MainShellTab.ATLAS
        if (isAtlasActive) {
          val syncBg = when {
            cloudSyncError != null -> BearishRed.copy(alpha = 0.16f)
            (isCloudUserSignedIn && isCloudSynced) || isPlatformWebLoggedIn -> BullishGreen.copy(alpha = 0.14f)
            isCloudUserSignedIn -> AccentCyan.copy(alpha = 0.14f)
            else -> AccentGold.copy(alpha = 0.14f)
          }
          val syncTint = when {
            cloudSyncError != null -> BearishRed
            (isCloudUserSignedIn && isCloudSynced) || isPlatformWebLoggedIn -> BullishGreen
            isCloudUserSignedIn -> AccentCyan
            else -> AccentGold
          }
          val syncLabel = when {
            cloudSyncError != null -> "Atlas Err"
            isCloudUserSignedIn && isCloudSynced -> "Atlas Sync"
            isPlatformWebLoggedIn -> "Chartink"
            isCloudUserSignedIn -> "Syncing"
            else -> "CI Login"
          }
          val syncIcon = when {
            cloudSyncError != null -> Icons.Rounded.CloudOff
            (isCloudUserSignedIn && isCloudSynced) || isPlatformWebLoggedIn -> Icons.Rounded.CloudDone
            else -> Icons.Rounded.CloudSync
          }
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(3.5.dp))
              .background(syncBg)
              .border(
                width = 0.5.dp,
                color = syncTint.copy(alpha = 0.55f),
                shape = RoundedCornerShape(3.5.dp)
              )
              .clickable { onOpenCloudAccount() }
              .padding(horizontal = 4.dp, vertical = 2.dp)
              .testTag("atlas_cloud_sync_button"),
            contentAlignment = Alignment.Center
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
              Icon(
                imageVector = syncIcon,
                contentDescription = "Chartink Cloud Sync",
                tint = syncTint,
                modifier = Modifier.size(8.dp)
              )
              Text(
                text = syncLabel,
                color = syncTint,
                fontSize = 7.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
              )
            }
          }
        }

        // Ultra-compact Refresh
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(3.5.dp))
            .background(BullishGreen)
            .clickable {
              if (isNonAtlasTab) {
                onRefreshTriggered()
              } else {
                executeProRefresh(forceImmediate = true, notifyViewModel = true)
              }
            }
            .padding(horizontal = 5.dp, vertical = 2.dp)
            .testTag("manual_refresh_btn"),
          contentAlignment = Alignment.Center
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
          ) {
            Icon(
              imageVector = Icons.Default.Refresh,
              contentDescription = "Refresh",
              tint = OnPrimaryGreen,
              modifier = Modifier.size(8.dp)
            )
            Text(
              text = "Refresh",
              color = OnPrimaryGreen,
              fontSize = 8.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              softWrap = false
            )
          }
        }

        // Atlas #488230 uses direct NSE/BSE live quote sync; unsupported Chartink web login removed.
      }
    }

    // VISUAL 30-SECOND REFRESH COUNTDOWN PROGRESS TRACK (Active ONLY during Open Market Hours)
    val countdownFraction = if (isMarketOpen && refreshIntervalSec > 0) {
      ((refreshIntervalSec - refreshCountdownSec).coerceAtLeast(0).toFloat() / refreshIntervalSec.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    } else {
      0f
    }
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(1.2.dp)
        .background(SurfaceBorder)
        .testTag("refresh_countdown_progress_bar")
    ) {
      if (isMarketOpen && countdownFraction > 0f) {
        Box(
          modifier = Modifier
            .fillMaxWidth(countdownFraction)
            .height(1.2.dp)
            .background(
              if (isRefreshUpdating) AccentCyan
              else if (isOnline) BullishGreen
              else AccentGold
            )
        )
      }
    }

    // Small Visual Offline Notification Strip
    AnimatedVisibility(visible = !isOnline) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(AccentGold.copy(alpha = 0.14f))
          .border(1.dp, AccentGold.copy(alpha = 0.35f))
          .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Icon(
            imageVector = Icons.Default.WifiOff,
            contentDescription = "Offline indicator",
            tint = AccentGold,
            modifier = Modifier.size(14.dp)
          )
          Text(
            text = "Offline Mode • Room Cache Active",
            color = AccentGold,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(4.dp))
              .background(AccentCyan.copy(alpha = 0.25f))
              .clickable { onOpenNativeDashboard() }
              .padding(horizontal = 8.dp, vertical = 3.dp)
          ) {
            Text("Cached Scanners", color = AccentCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
          }
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(4.dp))
              .background(AccentGold.copy(alpha = 0.25f))
              .clickable {
                if (useNativeEngine || hasLoadError) {
                  executeProRefresh(forceImmediate = true, notifyViewModel = true)
                } else if (!WebViewStabilityHelper.isWebViewDestroyed(webViewRef)) {
                  webViewRef?.settings?.cacheMode = if (isOnline) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK
                  webViewRef?.reload()
                }
              }
              .padding(horizontal = 8.dp, vertical = 3.dp)
          ) {
            Text("Retry", color = AccentGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
          }
        }
      }
    }

    AnimatedVisibility(visible = isLoading) {
      LinearProgressIndicator(
        progress = { (loadProgress / 100f).coerceIn(0.08f, 1f) },
        modifier = Modifier
          .fillMaxWidth()
          .height(2.5.dp),
        color = BullishGreen,
        trackColor = SurfaceDark
      )
    }

    // Subtle Live Atlas #488230 Last Updated & Realtime Refresh Interval Bar (when viewing live WebView)
    if (!isNonAtlasTab && !useNativeEngine && !hasLoadError) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(SurfaceDark)
          .border(width = 0.5.dp, color = SurfaceBorder)
          .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        val formattedUpdated = lastUpdatedText.trim().let { raw ->
          if (raw.isBlank()) "Atlas #488230 • Pull down to refresh"
          else if (raw.startsWith("Last", ignoreCase = true) || raw.startsWith("Updated", ignoreCase = true)) "Atlas #488230 • $raw"
          else "Atlas #488230 • Last updated: $raw"
        }
        Text(
          text = formattedUpdated,
          color = TextMuted,
          fontSize = 9.sp,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier
            .weight(1f)
            .testTag("atlas_web_last_updated")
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
                  .background(if (isSelected) BullishGreen.copy(alpha = 0.16f) else SurfaceVariantDark)
                  .border(
                    width = 0.6.dp,
                    color = if (isSelected) BullishGreen else SurfaceBorder,
                    shape = RoundedCornerShape(4.dp)
                  )
                  .clickable { onSelectRefreshInterval(sec) }
                  .padding(horizontal = 5.dp, vertical = 1.dp)
                  .testTag("atlas_web_interval_${sec}s")
              ) {
                Text(
                  text = "${sec / 60}m",
                  color = if (isSelected) BullishGreen else TextSecondary,
                  fontSize = 8.sp,
                  fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold
                )
              }
            }
          }
        }
      }
    }

    // Main Content Area: Live Chartink Atlas #488230 WebView (falls back to Native Engine only on crash/error)
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f)
    ) {
      if (useNativeEngine || hasLoadError) {
        if (isAtlasDashboardLiveSynced) {
          NativeChartinkEngineView(
            currentUrl = CHARTINK_ATLAS_DASHBOARD_URL,
            dashboards = effectiveDashboards,
            stocks = effectiveStocks,
            lastUpdatedText = lastUpdatedText,
            isRefreshing = isRefreshUpdating || isRefreshInProgress,
            hasCrashedWebView = WebViewStabilityHelper.isSurfaceStopped(WebViewSurface.CHARTINK_SCREENER),
            savedScannerVersions = savedScannerVersions,
            onRefreshTriggered = { executeProRefresh(forceImmediate = true, notifyViewModel = true) },
            onStockClicked = onStockClicked,
            onSaveCustomizedScanner = onSaveCustomizedScanner,
            onSaveScannerVersion = onSaveScannerVersion,
            onRestoreScannerVersion = onRestoreScannerVersion,
            onDeleteScannerVersion = onDeleteScannerVersion,
            onRestoreDefaultScanner = onRestoreDefaultScanner,
            onGetBaselineScanner = onGetBaselineScanner,
            onSwitchToAtlas = {
              currentUrl = CHARTINK_ATLAS_DASHBOARD_URL
            },
            onRetryLiveWeb = if (!WebViewStabilityHelper.isVirtualizedEmulatorEnvironment()) {
              {
                WebViewStabilityHelper.resetSurfaceCrashState(WebViewSurface.CHARTINK_SCREENER)
                useLightweightFallback = false
                useNativeEngine = false
                hasLoadError = false
                isLoading = true
                webViewRecreationKey++
              }
            } else {
              null
            },
            refreshIntervalSec = refreshIntervalSec,
            onSelectRefreshInterval = onSelectRefreshInterval,
            modifier = Modifier.fillMaxSize()
          )
        } else {
          // Never show a blank screen or unrelated hardcoded screeners while live #488230 widgets sync.
          val isEmulatorEnv = remember { WebViewStabilityHelper.isVirtualizedEmulatorEnvironment() }
          Box(
            modifier = Modifier
              .fillMaxSize()
              .background(BackgroundDark)
              .padding(16.dp)
              .testTag("atlas_live_unavailable_card"),
            contentAlignment = Alignment.Center
          ) {
            Card(
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = SurfaceDark),
              border = BorderStroke(1.dp, SurfaceBorder),
              modifier = Modifier.fillMaxWidth()
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                if (isRefreshUpdating) {
                  CircularProgressIndicator(
                    color = BullishGreen,
                    trackColor = SurfaceElevated,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(30.dp)
                  )
                } else {
                  Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Live Chartink dashboard status",
                    tint = AccentGold,
                    modifier = Modifier.size(28.dp)
                  )
                }
                Text(
                  text = "Chartink Atlas Dashboard (#488230)",
                  color = TextPrimary,
                  fontSize = 15.sp,
                  fontWeight = FontWeight.ExtraBold,
                  textAlign = TextAlign.Center
                )
                Text(
                  text = when {
                    isRefreshUpdating -> "Syncing live #488230 screeners and qualifying NSE/BSE stocks directly from Chartink..."
                    errorMessage.isNotBlank() -> errorMessage
                    !isOnline -> "You are currently offline. Reconnect to sync live Chartink Atlas #488230 screeners."
                    else -> "Tap Sync Live Data to load your live Chartink Atlas #488230 screeners, or open the dashboard in your browser."
                  },
                  color = TextSecondary,
                  fontSize = 12.sp,
                  textAlign = TextAlign.Center
                )
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  Button(
                    onClick = {
                      errorMessage = ""
                      executeProRefresh(forceImmediate = true, notifyViewModel = true)
                    },
                    colors = ButtonDefaults.buttonColors(
                      containerColor = BullishGreen,
                      contentColor = OnPrimaryGreen
                    ),
                    modifier = Modifier
                      .weight(1f)
                      .testTag("atlas_retry_live_dashboard_btn")
                  ) {
                    Text(
                      text = if (isRefreshUpdating) "Syncing..." else "Sync Live Data",
                      fontSize = 12.sp,
                      fontWeight = FontWeight.Bold,
                      maxLines = 1
                    )
                  }
                  if (!isEmulatorEnv) {
                    Button(
                      onClick = {
                        WebViewStabilityHelper.resetSurfaceCrashState(WebViewSurface.CHARTINK_SCREENER)
                        useLightweightFallback = false
                        useNativeEngine = false
                        hasLoadError = false
                        isLoading = true
                        errorMessage = ""
                        webViewRecreationKey++
                      },
                      colors = ButtonDefaults.buttonColors(
                        containerColor = SurfaceElevated,
                        contentColor = BullishGreen
                      ),
                      modifier = Modifier
                        .weight(1f)
                        .testTag("atlas_open_live_web_btn")
                    ) {
                      Text(
                        text = "Live Web",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                      )
                    }
                  }
                  Button(
                    onClick = {
                      try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(CHARTINK_ATLAS_DASHBOARD_URL))
                        context.startActivity(intent)
                      } catch (_: Exception) {
                      }
                    },
                    colors = ButtonDefaults.buttonColors(
                      containerColor = SurfaceElevated,
                      contentColor = AccentCyan
                    ),
                    modifier = Modifier
                      .weight(1f)
                      .testTag("atlas_open_in_browser_btn")
                  ) {
                    Text(
                      text = "Browser",
                      fontSize = 12.sp,
                      fontWeight = FontWeight.Bold,
                      maxLines = 1
                    )
                  }
                }
              }
            }
          }
        }
      } else {
        key(webViewRecreationKey) {
          AndroidView(
            modifier = Modifier
              .fillMaxSize()
              .testTag("chartink_screener_webview"),
            factory = { ctx ->
              val isDayBg = com.example.ui.theme.ThemeState.isDayMode
              val bgColorInt = android.graphics.Color.parseColor(if (isDayBg) "#F8FAFC" else "#090E1A")
              val webView = try {
                WebView(ctx).apply {
                setBackgroundColor(bgColorInt)
                webViewRef = this
                WebViewStabilityHelper.applyStableWebViewConfig(this)
                runCatching {
                  val cookieManager = CookieManager.getInstance()
                  cookieManager.setAcceptCookie(true)
                  cookieManager.setAcceptThirdPartyCookies(this, true)
                }

                settings.apply {
                  javaScriptEnabled = true
                  domStorageEnabled = true
                  databaseEnabled = false
                  useWideViewPort = !useLightweightFallback
                  loadWithOverviewMode = !useLightweightFallback
                  textZoom = 100
                  setSupportZoom(true)
                  builtInZoomControls = true
                  displayZoomControls = false
                  mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                  setCacheMode(if (isOnline) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ELSE_NETWORK)
                }
                if (!useLightweightFallback) {
                  setInitialScale(0)
                }

                // Enable downloads for Screener.in and Chartink export reports
                setDownloadListener { url, _, _, _, _ ->
                  try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    context.startActivity(intent)
                  } catch (_: Exception) {}
                }

                // Use the standard WebView request identity. Do not spoof Chrome or inject anti-detection scripts.

                // No JavaScript bridge is exposed to website content.

                webChromeClient = object : WebChromeClient() {
                  override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadProgress = newProgress
                    if (newProgress >= 90) {
                      isLoading = false
                      swipeRefreshLayoutRef?.isRefreshing = false
                    }
                  }
                }

                webViewClient = object : WebViewClient() {
                  override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                  ): WebResourceResponse? {
                    val url = request?.url?.toString()
                    if (request?.isForMainFrame == false && WebViewStabilityHelper.shouldBlockAdOrTrackerUrl(url)) {
                      return WebViewStabilityHelper.emptyNoContentResponse()
                    }
                    // Let Chromium/WebView fetch Chartink pages, assets, login and scans normally.
                    return super.shouldInterceptRequest(view, request)
                  }

                  override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    isLoading = true
                    hasLoadError = false
                    if (!url.isNullOrBlank()) {
                      currentUrl = url
                    }
                    canGoBack = view?.canGoBack() == true
                    canGoForward = view?.canGoForward() == true
                  }

                  override fun onPageFinished(view: WebView?, url: String?) {
                    isLoading = false
                    swipeRefreshLayoutRef?.isRefreshing = false
                    if (!url.isNullOrBlank()) {
                      currentUrl = url
                    }
                    canGoBack = view?.canGoBack() == true
                    canGoForward = view?.canGoForward() == true
                    if (!useLightweightFallback) {
                      // Persist the site's own login cookies. The original Chartink page is left intact.
                      CookieManager.getInstance().flush()
                    }
                    isRefreshInProgress = false
                  }

                  override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    canGoBack = view?.canGoBack() == true
                    canGoForward = view?.canGoForward() == true
                    if (!url.isNullOrBlank()) {
                      currentUrl = url
                    }
                  }

                  override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                  ) {
                    if (request?.isForMainFrame == true) {
                      if (!isOnline && view?.settings?.cacheMode != WebSettings.LOAD_CACHE_ELSE_NETWORK) {
                        view?.settings?.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                        view?.reload()
                        return
                      }
                      hasLoadError = true
                      isLoading = false
                      swipeRefreshLayoutRef?.isRefreshing = false
                      onWebDataTelemetryReported(true, "", "Chartink Network", null, true)
                      errorMessage = if (!isOnline) {
                        "You are currently offline. Please reconnect to the internet or tap Live Web to retry."
                      } else {
                        error?.description?.toString() ?: "Network connection error"
                      }
                    }
                  }

                  override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val target = request?.url?.toString().orEmpty()

                    if (target.contains("src=cf-block")) {
                      hasLoadError = true
                      isLoading = false
                      swipeRefreshLayoutRef?.isRefreshing = false
                      errorMessage = "Chartink security check intercepted request. Tap Live Web to retry."
                      return true
                    }

                    // Preserve original Chartink stock-detail navigation inside the website.

                    // Handle non-HTTP/HTTPS schemes (e.g. mailto, tel) via external intent
                    if (!target.startsWith("http://") && !target.startsWith("https://")) {
                      try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target))
                        context.startActivity(intent)
                        return true
                      } catch (_: Exception) {
                        return true
                      }
                    }

                    return false
                  }

                  override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                  ): Boolean {
                    // Detach and destroy dead WebView immediately before returning true
                    WebViewStabilityHelper.destroyWebViewSafely(view, isRendererAlreadyDead = true)
                    if (webViewRef === view) {
                      webViewRef = null
                    }
                    when (
                      WebViewStabilityHelper.recordSurfaceCrash(
                        surface = WebViewSurface.CHARTINK_SCREENER,
                        isAppInForeground = isAppInForeground
                      )
                    ) {
                      WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK -> {
                        useLightweightFallback = true
                        isLoading = true
                        hasLoadError = false
                        pendingCrashRecoveryNonce++
                      }
                      WebViewRecoveryAction.POSTPONE_UNTIL_FOREGROUND -> {
                        useLightweightFallback = true
                        isPendingCrashRecovery = true
                      }
                      WebViewRecoveryAction.SHOW_NATIVE_FALLBACK_UI -> {
                        useLightweightFallback = true
                        useNativeEngine = true
                        isLoading = false
                        hasLoadError = true
                        swipeRefreshLayoutRef?.isRefreshing = false
                        errorMessage = "Switched to crash-safe Native Pro Engine."
                      }
                    }
                    // Returning true notifies Android (aw_browser_terminator.cc) that the app handled the termination
                    return true
                  }
                }

                // Load live Chartink Atlas Dashboard #488230 URL; only render local HTML fallback
                // if a renderer crash happened AND real #488230 widgets were already synced live.
                val initialTarget = currentUrl.ifBlank { CHARTINK_ATLAS_DASHBOARD_URL }
                if (useLightweightFallback && isAtlasDashboardLiveSynced) {
                  loadDataWithBaseURL(initialTarget, buildFallbackChartinkHtml(initialTarget), "text/html", "UTF-8", null)
                } else {
                  loadUrl(initialTarget)
                }
              }
              } catch (_: Throwable) {
                Handler(Looper.getMainLooper()).post {
                  useNativeEngine = true
                  isLoading = false
                  errorMessage = "Device WebView unavailable. Using fast Native Atlas Engine."
                }
                null
              }

              SwipeRefreshLayout(ctx).apply {
                setBackgroundColor(bgColorInt)
                swipeRefreshLayoutRef = this
                val isDaySwipe = com.example.ui.theme.ThemeState.isDayMode
                setColorSchemeColors(
                  android.graphics.Color.parseColor(if (isDaySwipe) "#16A34A" else "#00E676"),
                  android.graphics.Color.parseColor(if (isDaySwipe) "#0284C7" else "#00F0FF")
                )
                setProgressBackgroundColorSchemeColor(
                  android.graphics.Color.parseColor(if (isDaySwipe) "#FFFFFF" else "#101726")
                )

                setOnChildScrollUpCallback { _, _ ->
                  webView != null && (webView.canScrollVertically(-1) || webView.scrollY > 0)
                }

                setOnRefreshListener {
                  executeProRefresh(forceImmediate = true)
                }

                if (webView != null) {
                  addView(
                    webView,
                    android.view.ViewGroup.LayoutParams(
                      android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                      android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    )
                  )
                }
              }
            },
            update = { swipeLayout ->
              swipeRefreshLayoutRef = swipeLayout
              val targetVisibility = if (activeTab != MainShellTab.ATLAS) View.INVISIBLE else View.VISIBLE
              if (swipeLayout.visibility != targetVisibility) {
                swipeLayout.visibility = targetVisibility
              }
              for (i in 0 until swipeLayout.childCount) {
                val child = swipeLayout.getChildAt(i)
                if (child is WebView && child.visibility != targetVisibility) {
                  child.visibility = targetVisibility
                }
              }
            },
            onRelease = { swipeLayout ->
              for (i in 0 until swipeLayout.childCount) {
                val child = swipeLayout.getChildAt(i)
                if (child is WebView) {
                  WebViewStabilityHelper.destroyWebViewSafely(child)
                  if (webViewRef === child) {
                    webViewRef = null
                  }
                }
              }
              if (swipeRefreshLayoutRef === swipeLayout) {
                swipeRefreshLayoutRef = null
              }
            }
          )
        }
      }

      // Active Native Tab Overlay (GROW Screener, PORTFOLIO, or WATCHLIST)
      // Preserves underlying Atlas WebView state so switching tabs is instantaneous
      when (activeTab) {
        MainShellTab.ATLAS -> Unit
        MainShellTab.GROW -> growTabContent?.invoke(Modifier.fillMaxSize())
        MainShellTab.PORTFOLIO -> portfolioTabContent?.invoke(Modifier.fillMaxSize())
        MainShellTab.WATCHLIST -> watchlistTabContent?.invoke(Modifier.fillMaxSize())
      }

      // Expandable Market & Data Telemetry Popover anchored at TopStart (when user taps top-bar MarketStatusBadge / DataHealthIndicator).
      // Bottom market status popup removed since MarketStatusBadge and DataHealthIndicator are integrated in the top bar.
      val isRefreshing = isRefreshInProgress || isRefreshUpdating
      Column(
        modifier = Modifier
          .align(Alignment.TopStart)
          .padding(start = 8.dp, top = 6.dp)
      ) {
        AnimatedVisibility(visible = isTelemetryPopoverExpanded) {
          Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark.copy(alpha = 0.98f)),
            border = BorderStroke(1.dp, SurfaceBorder),
            modifier = Modifier
              .width(276.dp)
              .testTag("market_data_telemetry_card")
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = "MARKET & FEED TELEMETRY",
                  color = AccentCyan,
                  fontSize = 9.5.sp,
                  fontWeight = FontWeight.ExtraBold
                )
                Text(
                  text = "Close ✕",
                  color = TextSecondary,
                  fontSize = 9.sp,
                  modifier = Modifier.clickable { isTelemetryPopoverExpanded = false }
                )
              }

              TelemetryKeyValueRow(
                label = "Market Status:",
                value = marketDataTelemetry.marketStatus,
                valueColor = if (marketDataTelemetry.isMarketOpen) BullishGreen else Color(0xFF94A3B8)
              )
              TelemetryKeyValueRow(
                label = "Dashboard Refresh:",
                value = if (isRefreshing) DashboardRefreshState.UPDATING.label else marketDataTelemetry.refreshState.label,
                valueColor = when {
                  isRefreshing -> AccentCyan
                  marketDataTelemetry.refreshState == DashboardRefreshState.REFRESH_FAILED -> BearishRed
                  !marketDataTelemetry.isMarketOpen -> Color(0xFF94A3B8)
                  else -> BullishGreen
                }
              )
              TelemetryKeyValueRow(
                label = "Data Status:",
                value = marketDataTelemetry.dataStatus.label,
                valueColor = when (marketDataTelemetry.dataStatus) {
                  ActualMarketDataStatus.REAL_TIME -> BullishGreen
                  ActualMarketDataStatus.DELAYED -> AccentGold
                  ActualMarketDataStatus.STALE_DATA -> BearishRed
                  ActualMarketDataStatus.MARKET_CLOSED -> Color(0xFF94A3B8)
                }
              )
              TelemetryKeyValueRow(
                label = "Exchange Data Time:",
                value = marketDataTelemetry.exchangeDataTime,
                valueColor = TextPrimary
              )
              TelemetryKeyValueRow(
                label = "Last Fetch:",
                value = marketDataTelemetry.lastFetchTime,
                valueColor = TextPrimary
              )
              TelemetryKeyValueRow(
                label = "Actual Data Delay:",
                value = marketDataTelemetry.actualDelayFormatted,
                valueColor = if (marketDataTelemetry.dataStatus == ActualMarketDataStatus.DELAYED ||
                  marketDataTelemetry.dataStatus == ActualMarketDataStatus.STALE_DATA
                ) AccentGold else BullishGreen
              )
              TelemetryKeyValueRow(
                label = "Data Provider:",
                value = marketDataTelemetry.dataProvider,
                valueColor = TextSecondary
              )
              if (!marketDataTelemetry.isMarketOpen) {
                TelemetryKeyValueRow(
                  label = "Next Market Open:",
                  value = marketDataTelemetry.nextMarketOpenText,
                  valueColor = AccentCyan
                )
              }
              marketDataTelemetry.subscriptionNote?.let { note ->
                Text(
                  text = note,
                  color = AccentGold,
                  fontSize = 8.5.sp,
                  lineHeight = 11.sp,
                  modifier = Modifier.padding(top = 2.dp)
                )
              }
            }
          }
        }
      }
    }

    // Extreme Compact Bottom Navigation Bar: ONLY [ ATLAS ] [ GROW ] [ PORTFOLIO ] [ WATCHLIST ]
    CompactFourTabBottomBar(
      activeTab = activeTab,
      onSelectTab = { tab ->
        activeTab = tab
        onSelectTab(tab)
        if (tab == MainShellTab.ATLAS) {
          if (useNativeEngine) {
            currentUrl = CHARTINK_ATLAS_DASHBOARD_URL
          } else if (!currentUrl.contains("/dashboard/") && !hasLoadError) {
            currentUrl = CHARTINK_ATLAS_DASHBOARD_URL
            if (useLightweightFallback) {
              webViewRef?.loadDataWithBaseURL(
                CHARTINK_ATLAS_DASHBOARD_URL,
                buildFallbackChartinkHtml(CHARTINK_ATLAS_DASHBOARD_URL),
                "text/html",
                "UTF-8",
                null
              )
            } else {
              webViewRef?.loadUrl(CHARTINK_ATLAS_DASHBOARD_URL)
            }
          }
        }
      }
    )
  }

  LaunchedEffect(fallbackCustomizationNonce) {
    if (fallbackCustomizationNonce > 0 &&
      !useNativeEngine &&
      useLightweightFallback &&
      !hasLoadError &&
      !WebViewStabilityHelper.isWebViewDestroyed(webViewRef)
    ) {
      val target = currentUrl.ifBlank { CHARTINK_ATLAS_DASHBOARD_URL }
      webViewRef?.loadDataWithBaseURL(
        target,
        buildFallbackChartinkHtml(target),
        "text/html",
        "UTF-8",
        null
      )
    }
  }

  val editingWebScanner = editingWebScannerId?.let { targetId ->
    effectiveDashboards.asSequence().flatMap { it.scanners.asSequence() }.firstOrNull { it.id == targetId }
  }
  if (editingWebScanner != null && onSaveCustomizedScanner != null) {
    AtlasScannerCustomizeDialog(
      scanner = editingWebScanner,
      baselineScanner = onGetBaselineScanner(editingWebScanner.id),
      savedVersions = savedScannerVersions[editingWebScanner.id].orEmpty(),
      onDismiss = { editingWebScannerId = null },
      onSaveCustomized = { updated, setAsDefault ->
        onSaveCustomizedScanner(updated, setAsDefault)
        editingWebScannerId = null
        fallbackCustomizationNonce++
      },
      onSaveVersion = { snapshot, versionName ->
        onSaveScannerVersion?.invoke(snapshot, versionName)
        fallbackCustomizationNonce++
      },
      onRestoreVersion = { versionId ->
        onRestoreScannerVersion?.invoke(editingWebScanner.id, versionId)
        editingWebScannerId = null
        fallbackCustomizationNonce++
      },
      onDeleteVersion = { versionId ->
        onDeleteScannerVersion?.invoke(editingWebScanner.id, versionId)
      },
      onRestoreDefault = {
        onRestoreDefaultScanner?.invoke(editingWebScanner.id)
        editingWebScannerId = null
        fallbackCustomizationNonce++
      }
    )
  }
}

@Composable
private fun CompactFourTabBottomBar(
  activeTab: MainShellTab,
  onSelectTab: (MainShellTab) -> Unit,
  modifier: Modifier = Modifier
) {
  val growwGreen = Color(0xFF00D09C)
  Surface(
    modifier = modifier
      .fillMaxWidth()
      .wrapContentHeight()
      .testTag("compact_bottom_nav"),
    color = SurfaceDark,
    shadowElevation = 2.dp,
    border = BorderStroke(0.5.dp, SurfaceBorder)
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .wrapContentHeight()
        .navigationBarsPadding()
        .padding(horizontal = 5.dp, vertical = 2.dp),
      horizontalArrangement = Arrangement.spacedBy(3.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      BottomShellTabPill(
        label = "ATLAS",
        icon = Icons.Default.GridView,
        selected = activeTab == MainShellTab.ATLAS,
        activeColor = AccentGold,
        onClick = { onSelectTab(MainShellTab.ATLAS) },
        modifier = Modifier
          .weight(1f)
          .testTag("nav_atlas_button")
      )
      BottomShellTabPill(
        label = "GROW",
        icon = Icons.Default.TrendingUp,
        selected = activeTab == MainShellTab.GROW,
        activeColor = growwGreen,
        onClick = { onSelectTab(MainShellTab.GROW) },
        modifier = Modifier
          .weight(1f)
          .testTag("nav_groww_button")
      )
      BottomShellTabPill(
        label = "PORTFOLIO",
        icon = Icons.Default.AccountBalanceWallet,
        selected = activeTab == MainShellTab.PORTFOLIO,
        activeColor = AccentCyan,
        onClick = { onSelectTab(MainShellTab.PORTFOLIO) },
        modifier = Modifier
          .weight(1f)
          .testTag("nav_portfolio_button")
      )
      BottomShellTabPill(
        label = "WATCHLIST",
        icon = Icons.Default.Bookmark,
        selected = activeTab == MainShellTab.WATCHLIST,
        activeColor = AccentPurple,
        onClick = { onSelectTab(MainShellTab.WATCHLIST) },
        modifier = Modifier
          .weight(1f)
          .testTag("nav_watchlist_button")
      )
    }
  }
}

@Composable
private fun BottomShellTabPill(
  label: String,
  icon: ImageVector,
  selected: Boolean,
  activeColor: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  Box(
    modifier = modifier
      .height(26.dp)
      .clip(RoundedCornerShape(4.dp))
      .background(if (selected) activeColor else SurfaceVariantDark)
      .border(
        width = 0.6.dp,
        color = if (selected) activeColor else activeColor.copy(alpha = 0.45f),
        shape = RoundedCornerShape(4.dp)
      )
      .clickable { onClick() }
      .padding(horizontal = 4.dp),
    contentAlignment = Alignment.Center
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = if (selected) OnPrimaryGreen else activeColor,
        modifier = Modifier.size(10.dp)
      )
      Text(
        text = label,
        color = if (selected) OnPrimaryGreen else TextPrimary,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.2.sp,
        maxLines = 1,
        softWrap = false
      )
    }
  }
}

@Composable
private fun TelemetryKeyValueRow(
  label: String,
  value: String,
  valueColor: Color
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(
      text = label,
      color = TextSecondary,
      fontSize = 9.sp,
      fontWeight = FontWeight.Medium,
      maxLines = 1,
      softWrap = false
    )
    Spacer(modifier = Modifier.width(6.dp))
    Text(
      text = value,
      color = valueColor,
      fontSize = 9.sp,
      fontWeight = FontWeight.Bold,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      textAlign = TextAlign.End
    )
  }
}
