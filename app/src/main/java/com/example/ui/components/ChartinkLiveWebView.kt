package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import android.view.View
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.data.model.Dashboard
import com.example.data.model.Stock
import com.example.data.network.ChartinkScannedStockDto
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.OnPrimaryGreen
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.WebViewRecoveryAction
import com.example.util.WebViewStabilityHelper
import com.example.util.WebViewSurface
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ChartinkLiveWebView(
  dashboard: Dashboard,
  stocks: List<Stock>,
  isProAutoRefresh: Boolean,
  refreshIntervalSec: Int,
  onScrapedLiveStocks: (List<ChartinkScannedStockDto>) -> Unit,
  onRequestBatchQuotes: (symbolsJson: String, onResultJson: (String) -> Unit) -> Unit = { _, _ -> },
  onStockClicked: (String) -> Unit = {},
  modifier: Modifier = Modifier
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val dashboardId = dashboard.id
  val targetUrl = "https://chartink.com/dashboard/$dashboardId"

  var isLoading by remember {
    mutableStateOf(!WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.LIVE_WIDGET))
  }
  var progress by remember { mutableIntStateOf(20) }
  var desktopMode by remember { mutableStateOf(true) }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var lastSyncedCount by remember { mutableIntStateOf(0) }
  var loadedDashboardKey by remember { mutableStateOf("") }
  var webViewRecreationKey by remember { mutableIntStateOf(0) }
  var pendingCrashRecoveryNonce by remember { mutableIntStateOf(0) }
  var isAppInForeground by remember { mutableStateOf(true) }
  var isPendingForegroundRecovery by remember { mutableStateOf(false) }
  var hasRendererCrashed by remember {
    mutableStateOf(WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.LIVE_WIDGET))
  }

  val cleanHttpClient = remember {
    com.example.data.remote.NetworkModule.newSharedClientBuilder()
      .connectTimeout(6, TimeUnit.SECONDS)
      .readTimeout(6, TimeUnit.SECONDS)
      .followRedirects(true)
      .build()
  }

  val proRefreshAndScrapeJs = """
    (function() {
      try {
        if (typeof manualTickRefresh === 'function') {
          manualTickRefresh();
          return;
        }
        var bodyText = document.body ? document.body.innerText : '';
        if (bodyText.indexOf('Please open Chartink in your browser') !== -1 ||
            bodyText.indexOf('embedded browser') !== -1) {
          if (window.ChartinkProBridge && window.ChartinkProBridge.onBlockedByEmbeddedCheck) {
            window.ChartinkProBridge.onBlockedByEmbeddedCheck();
          }
          return;
        }
        var refreshBtns = document.querySelectorAll('.fa-refresh, .fa-sync, [title*="Refresh"], .refresh-widget, button.refresh');
        refreshBtns.forEach(function(btn) { btn.click(); });
      } catch(e) {}
    })();
  """.trimIndent()

  fun renderExactProWebEngine(wv: WebView?) {
    val html = ChartinkWebEngineHtml.buildExactDashboardWebHtml(
      dashboard = dashboard,
      stocks = stocks,
      desktopGridMode = desktopMode,
      refreshIntervalSec = refreshIntervalSec
    )
    wv?.loadDataWithBaseURL(
      targetUrl,
      html,
      "text/html",
      "UTF-8",
      null
    )
  }

  LaunchedEffect(isProAutoRefresh, refreshIntervalSec, dashboardId, hasRendererCrashed) {
    while (isProAutoRefresh && !hasRendererCrashed) {
      delay(refreshIntervalSec * 1000L)
      if (isAppInForeground) {
        WebViewStabilityHelper.evaluateJavascriptSafe(webViewRef, proRefreshAndScrapeJs)
      }
    }
  }

  LaunchedEffect(pendingCrashRecoveryNonce) {
    if (pendingCrashRecoveryNonce > 0) {
      delay(800L)
      if (WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.LIVE_WIDGET)) {
        hasRendererCrashed = true
        isLoading = false
      } else if (isAppInForeground) {
        hasRendererCrashed = false
        isLoading = true
        webViewRecreationKey++
      } else {
        isPendingForegroundRecovery = true
      }
    }
  }

  Column(modifier = modifier.fillMaxSize()) {
    // Fixed Single-Line Pro WebView Control Strip (no vertical text wrapping!)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .background(SurfaceDark)
        .border(1.dp, SurfaceBorder)
        .padding(horizontal = 10.dp, vertical = 7.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        Box(
          modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(BullishGreen)
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "LIVE WEB: chartink.com/dashboard/$dashboardId",
            color = AccentCyan,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = if (lastSyncedCount > 0) "Synced $lastSyncedCount rows • Pro ${refreshIntervalSec}s"
            else "Realtime Pro Auto-Refresh (${refreshIntervalSec}s)",
            color = TextSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        // Pro Grid / Mobile Layout Toggle
        Row(
          modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(SurfaceElevated)
            .clickable {
              desktopMode = !desktopMode
              renderExactProWebEngine(webViewRef)
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          Icon(
            imageVector = if (desktopMode) Icons.Default.Computer else Icons.Default.PhoneAndroid,
            contentDescription = "Viewport",
            tint = AccentGold,
            modifier = Modifier.size(13.dp)
          )
          Text(
            text = if (desktopMode) "2-Col Grid" else "1-Col",
            color = AccentGold,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
          )
        }

        // Instant Sync Now Button
        Row(
          modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(BullishGreen)
            .clickable {
              WebViewStabilityHelper.evaluateJavascriptSafe(webViewRef, proRefreshAndScrapeJs)
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          Icon(
            imageVector = Icons.Default.Refresh,
            contentDescription = "Refresh",
            tint = OnPrimaryGreen,
            modifier = Modifier.size(13.dp)
          )
          Text(
            text = "Sync Now",
            color = OnPrimaryGreen,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
          )
        }

        // External Chrome Launcher Button
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(SurfaceElevated)
            .clickable {
              try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
                context.startActivity(intent)
              } catch (_: Exception) {
              }
            }
            .padding(horizontal = 7.dp, vertical = 6.dp),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = Icons.Default.OpenInNew,
            contentDescription = "Open in Browser",
            tint = AccentCyan,
            modifier = Modifier.size(14.dp)
          )
        }
      }
    }

    AnimatedVisibility(visible = isLoading) {
      LinearProgressIndicator(
        progress = { (progress / 100f).coerceIn(0.1f, 1f) },
        modifier = Modifier
          .fillMaxWidth()
          .height(3.dp),
        color = BullishGreen,
        trackColor = SurfaceDark
      )
    }

    if (hasRendererCrashed) {
      NativeChartinkEngineView(
        currentUrl = targetUrl,
        dashboards = listOf(dashboard),
        stocks = stocks,
        lastUpdatedText = "Realtime Pro (${refreshIntervalSec}s)",
        isRefreshing = false,
        hasCrashedWebView = WebViewStabilityHelper.isSurfaceStopped(WebViewSurface.LIVE_WIDGET),
        onRefreshTriggered = {},
        onStockClicked = { sym, _, _, _, _, _ -> onStockClicked(sym) },
        onSwitchToAtlas = {},
        onRetryLiveWeb = if (!WebViewStabilityHelper.isVirtualizedEmulatorEnvironment()) {
          {
            WebViewStabilityHelper.resetSurfaceCrashState(WebViewSurface.LIVE_WIDGET)
            hasRendererCrashed = false
            isLoading = true
            webViewRecreationKey++
          }
        } else {
          null
        },
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f)
      )
    } else {
      key(webViewRecreationKey) {
        AndroidView(
          modifier = Modifier
            .fillMaxSize()
            .weight(1f)
            .testTag("chartink_live_webview"),
          factory = { ctx ->
            WebView(ctx).apply {
              webViewRef = this
              WebViewStabilityHelper.applyStableWebViewConfig(this)
              CookieManager.getInstance().setAcceptCookie(true)
              CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            settings.apply {
              javaScriptEnabled = true
              domStorageEnabled = true
              databaseEnabled = false
              useWideViewPort = false
              loadWithOverviewMode = false
              setSupportZoom(true)
              builtInZoomControls = true
              displayZoomControls = false
              mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
              cacheMode = WebSettings.LOAD_DEFAULT
              // Standard Desktop Chrome UA without "; wv" or "Version/4.0" WebView markers
              userAgentString =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
            }

            addJavascriptInterface(
              object {
                @JavascriptInterface
                fun onStocksScraped(jsonStr: String) {
                  try {
                    val arr = JSONArray(jsonStr)
                    val parsed = mutableListOf<ChartinkScannedStockDto>()
                    for (i in 0 until arr.length()) {
                      val obj = arr.optJSONObject(i) ?: continue
                      val sym = com.example.data.network.ChartinkDataParserService.normalizeSymbol(obj.optString("symbol", ""))
                      if (sym.isNotBlank()) {
                        val rawClose = if (obj.has("close") && !obj.isNull("close")) obj.optDouble("close", 0.0) else 0.0
                        val rawPerChg = if (obj.has("perChg") && !obj.isNull("perChg")) obj.optDouble("perChg", 0.0) else 0.0
                        val rawVol = if (obj.has("volume") && !obj.isNull("volume")) obj.optLong("volume", 0L) else 0L
                        parsed.add(
                          ChartinkScannedStockDto(
                            sr = obj.optInt("sr", i + 1),
                            symbol = sym,
                            name = com.example.data.network.ChartinkDataParserService.stripHtmlTags(obj.optString("name", sym)).ifBlank { sym },
                            bseCode = "",
                            close = if (rawClose.isNaN() || rawClose < 0.0) 0.0 else rawClose,
                            perChg = if (rawPerChg.isNaN()) 0.0 else rawPerChg,
                            volume = rawVol.coerceAtLeast(0L)
                          )
                        )
                      }
                    }
                    if (parsed.isNotEmpty()) {
                      Handler(Looper.getMainLooper()).post {
                        lastSyncedCount = parsed.size
                        onScrapedLiveStocks(parsed)
                      }
                    }
                  } catch (_: Exception) {
                  }
                }

                @JavascriptInterface
                fun onStockSelected(symbol: String) {
                  Handler(Looper.getMainLooper()).post {
                    onStockClicked(symbol)
                  }
                }

                @JavascriptInterface
                fun onBlockedByEmbeddedCheck() {
                  Handler(Looper.getMainLooper()).post {
                    renderExactProWebEngine(this@apply)
                  }
                }
              },
              "ChartinkProBridge"
            )

            addJavascriptInterface(
              object {
                @JavascriptInterface
                fun onStockRowClicked(
                  symbol: String,
                  name: String,
                  priceStr: String,
                  perChgStr: String,
                  volumeStr: String,
                  extraColsJson: String
                ) {
                  Handler(Looper.getMainLooper()).post {
                    onStockClicked(symbol)
                  }
                }

                @JavascriptInterface
                fun requestBatchQuotes(symbolsJson: String) {
                  if (symbolsJson.isBlank()) return
                  onRequestBatchQuotes(symbolsJson) { resultJson ->
                    Handler(Looper.getMainLooper()).post {
                      val escaped = org.json.JSONObject.quote(resultJson)
                      WebViewStabilityHelper.evaluateJavascriptSafe(
                        webViewRef,
                        "if (window.onBatchQuotesReceived) window.onBatchQuotesReceived($escaped);"
                      )
                    }
                  }
                }
              },
              "ChartinkAppBridge"
            )

            webChromeClient = object : WebChromeClient() {
              override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress = newProgress
                if (newProgress >= 90) {
                  isLoading = false
                }
              }
            }

            webViewClient = object : WebViewClient() {
              override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
              ): WebResourceResponse? {
                val reqUrl = request?.url?.toString().orEmpty()
                if (WebViewStabilityHelper.shouldBlockAdOrTrackerUrl(reqUrl)) {
                  return WebViewStabilityHelper.emptyNoContentResponse()
                }
                // Intercept main document navigation to chartink.com to strip Android's X-Requested-With header,
                // or serve lightweight native HTML directly on virtualized emulators to avoid Chromium code -1 crashes.
                if (request?.isForMainFrame == true && reqUrl.contains("chartink.com/dashboard")) {
                  if (WebViewStabilityHelper.shouldAvoidHeavyExternalWebView()) {
                    val safeHtml = ChartinkWebEngineHtml.buildExactDashboardWebHtml(
                      dashboard = dashboard,
                      stocks = stocks,
                      desktopGridMode = desktopMode,
                      refreshIntervalSec = refreshIntervalSec
                    )
                    return WebResourceResponse(
                      "text/html",
                      "UTF-8",
                      ByteArrayInputStream(safeHtml.toByteArray(Charsets.UTF_8))
                    )
                  }
                  try {
                    val okReq = Request.Builder()
                      .url(reqUrl)
                      .header(
                        "User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
                      )
                      .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                      .header("Sec-CH-UA", "\"Chromium\";v=\"128\", \"Not;A=Brand\";v=\"24\", \"Google Chrome\";v=\"128\"")
                      .header("Sec-CH-UA-Mobile", "?0")
                      .header("Sec-CH-UA-Platform", "\"Windows\"")
                      .header("Sec-Fetch-Dest", "document")
                      .header("Sec-Fetch-Mode", "navigate")
                      .header("Sec-Fetch-Site", "none")
                      .header("Upgrade-Insecure-Requests", "1")
                      .get()
                      .build()

                    cleanHttpClient.newCall(okReq).execute().use { resp ->
                      val rawHtml = resp.body?.string().orEmpty()
                      val isBlockedOrEmpty = !resp.isSuccessful ||
                        rawHtml.isBlank() ||
                        rawHtml.contains("Please open Chartink in your browser", ignoreCase = true) ||
                        rawHtml.contains("embedded browser", ignoreCase = true) ||
                        rawHtml.contains("cf-browser-verification", ignoreCase = true)

                      val finalHtml = if (isBlockedOrEmpty) {
                        ChartinkWebEngineHtml.buildExactDashboardWebHtml(
                          dashboard = dashboard,
                          stocks = stocks,
                          desktopGridMode = desktopMode,
                          refreshIntervalSec = refreshIntervalSec
                        )
                      } else {
                        rawHtml.replaceFirst(
                          "<head>",
                          "<head>${ChartinkWebEngineHtml.stealthBrowserShimJs}",
                          ignoreCase = true
                        )
                      }

                      return WebResourceResponse(
                        "text/html",
                        "UTF-8",
                        ByteArrayInputStream(finalHtml.toByteArray(Charsets.UTF_8))
                      )
                    }
                  } catch (_: Exception) {
                    val fallbackHtml = ChartinkWebEngineHtml.buildExactDashboardWebHtml(
                      dashboard = dashboard,
                      stocks = stocks,
                      desktopGridMode = desktopMode,
                      refreshIntervalSec = refreshIntervalSec
                    )
                    return WebResourceResponse(
                      "text/html",
                      "UTF-8",
                      ByteArrayInputStream(fallbackHtml.toByteArray(Charsets.UTF_8))
                    )
                  }
                }
                return super.shouldInterceptRequest(view, request)
              }

              override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                isLoading = true
              }

              override fun onPageFinished(view: WebView?, url: String?) {
                isLoading = false
                view?.evaluateJavascript(proRefreshAndScrapeJs, null)
              }

              override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return false
              }

              override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
              ): Boolean {
                WebViewStabilityHelper.destroyWebViewSafely(view, isRendererAlreadyDead = true)
                if (webViewRef === view) {
                  webViewRef = null
                }
                when (
                  WebViewStabilityHelper.recordSurfaceCrash(
                    surface = WebViewSurface.LIVE_WIDGET,
                    isAppInForeground = isAppInForeground
                  )
                ) {
                  WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK -> {
                    isLoading = true
                    hasRendererCrashed = false
                    pendingCrashRecoveryNonce++
                  }
                  WebViewRecoveryAction.POSTPONE_UNTIL_FOREGROUND -> {
                    isPendingForegroundRecovery = true
                  }
                  WebViewRecoveryAction.SHOW_NATIVE_FALLBACK_UI -> {
                    isLoading = false
                    hasRendererCrashed = true
                  }
                }
                return true
              }
            }

            loadedDashboardKey = "$dashboardId-$desktopMode"
            renderExactProWebEngine(this)
          }
        },
        update = { webView ->
          val desiredKey = "$dashboardId-$desktopMode"
          if (loadedDashboardKey != desiredKey) {
            loadedDashboardKey = desiredKey
            renderExactProWebEngine(webView)
          }
        },
        onRelease = { view ->
          WebViewStabilityHelper.destroyWebViewSafely(view)
          if (webViewRef === view) {
            webViewRef = null
          }
        }
      )
      }
    }
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> {
          isAppInForeground = true
          if (!hasRendererCrashed) {
            WebViewStabilityHelper.setPausedSafe(webViewRef, paused = false)
          }
          if (isPendingForegroundRecovery) {
            isPendingForegroundRecovery = false
            if (WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.LIVE_WIDGET)) {
              hasRendererCrashed = true
              isLoading = false
            } else {
              hasRendererCrashed = false
              isLoading = true
              webViewRecreationKey++
            }
          }
        }
        Lifecycle.Event.ON_PAUSE -> {
          isAppInForeground = false
          WebViewStabilityHelper.setPausedSafe(webViewRef, paused = true)
        }
        else -> {}
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      WebViewStabilityHelper.destroyWebViewSafely(webViewRef)
      webViewRef = null
    }
  }
}
