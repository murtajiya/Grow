package com.example.chartink

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.example.R
import com.example.GrowApplication
import com.example.data.repository.LiveMarketTick
import com.example.data.repository.MarketRepository
import com.example.util.WebViewRecoveryAction
import com.example.util.WebViewStabilityHelper
import com.example.util.WebViewSurface
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

enum class ChartinkConnState(val label: String) {
    CONNECTED("CONNECTED"),
    REFRESHING("REFRESHING"),
    OFFLINE("OFFLINE"),
    UNREACHABLE("UNREACHABLE"),
    DELAYED("DATA DELAYED"),
}

data class ChartinkUiSnapshot(
    val connState: ChartinkConnState = ChartinkConnState.CONNECTED,
    val statusDetail: String = "",
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val pageLoading: Boolean = true,
    val loadProgress: Int = 0,
    val loadError: String? = null,
    val currentUrl: String = Config.HOME_URL,
    val autoRefreshEnabled: Boolean = true,
    val autoRefreshIntervalSec: Int = Config.DEFAULT_REFRESH_INTERVAL_SEC,
    val runOutsideMarketHours: Boolean = false,
    val interceptStockLinks: Boolean = false,
    val liveAlertsEnabled: Boolean = true,
)

/**
 * Hosts the embedded Chartink WebView, market-hours [RefreshController], [NetworkMonitor],
 * popup dialogs, and fast-loading optimizations (persistent instance, HTTP caching, and
 * third-party ad/tracker blocking).
 *
 * Security invariants:
 * - Never bypasses SSL certificate validation.
 * - [GrowChartBridge] is bound only on the main WebView (never popups), validates every ticker
 *   against a strict allowlist regex, and only accepts calls when the active URL is HTTPS on chartink.com.
 * - Only injects safe DOM-API scripts from [PageScripts] on verified HTTPS chartink.com origins.
 */
class ChartinkAtlasWebViewHost(
    initialContext: Context,
    @Volatile
    private var onLaunchFileChooser: (Intent, ValueCallback<Array<Uri>>) -> Boolean,
    @Volatile
    private var onOpenStockChart: (String) -> Unit = {},
) : RefreshController.Host {

    private val appContext: Context = initialContext.applicationContext
    private val contextWrapper: MutableContextWrapper = MutableContextWrapper(initialContext)
    private val context: Context get() = contextWrapper

    val container: FrameLayout = FrameLayout(contextWrapper).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(Color.WHITE)
        visibility = View.INVISIBLE
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val bridgeIoScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )
    private val popups = ArrayList<Pair<Dialog, WebView>>()

    private val calendar: MarketCalendar = loadMarketCalendar(appContext)
    val controller: RefreshController = RefreshController(calendar, this)
    val network: NetworkMonitor = NetworkMonitor(appContext) { online -> onNetworkChanged(online) }

    override var webView: WebView? = null
        private set

    private var activityResumed = true
    @Volatile
    private var screenInteractive = com.example.GrowApplication.isScreenInteractive()
    private var tabVisible = false
    private var destroyed = false
    private var pageLoading = false
    private var loadProgress = 0
    private var loadError: String? = null
    private var failedUrl: String? = null
    private var renderRecoveryCount = 0
    private var errorRecoveryAttempts = 0
    private var receivedHttpErrorOnCurrentLoad = false
    private var downX = 0f
    private var downY = 0f
    @Volatile
    private var interceptStockLinks: Boolean = prefs.getBoolean(KEY_INTERCEPT_STOCK_LINKS, false)
    @Volatile
    private var liveAlertsEnabled: Boolean = AtlasLiveAlertStore.isLiveAlertsEnabled(context)

    private val _uiState = MutableStateFlow(ChartinkUiSnapshot())
    val uiState: StateFlow<ChartinkUiSnapshot> = _uiState.asStateFlow()

    private val statusTick = object : Runnable {
        override fun run() {
            if (destroyed || !activityResumed || !tabVisible) return
            publishState()
            handler.postDelayed(this, STATUS_TICK_INTERVAL_MS)
        }
    }

    @Volatile
    private var resolvedChromeUa: String = FALLBACK_CHROME_UA
    @Volatile
    private var resolvedSecChUa: String = buildSecChUaHeader(FALLBACK_CHROME_UA)

    /**
     * Dedicated OkHttpClient for Chartink GET/HEAD requests in [BaseClient.shouldInterceptRequest].
     *
     * Android WebView forcibly injects `X-Requested-With: <packageName>` at the Chromium layer
     * (Google cancelled the header deprecation), which causes Chartink to return its
     * "Please open Chartink in your browser" screen. Routing Chartink GET/HEAD requests through
     * OkHttp with `followRedirects(false)` and full [CookieManager] sync removes `X-Requested-With`
     * completely while keeping strict TLS verification, redirects, sessions, and cookies intact.
     */
    private val chartinkHttpClient: OkHttpClient =
        com.example.data.remote.NetworkModule.newChartinkHttpClient()

    init {
        network.start()
        val initialUrl = prefs.getString(KEY_LAST_DASHBOARD, null) ?: Config.HOME_URL
        if (WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.CHARTINK_SCREENER)) {
            webView = null
            showError(
                if (WebViewStabilityHelper.shouldAvoidHeavyExternalWebView()) {
                    "Embedded Chartink WebView is paused in emulator safe mode to prevent Chromium renderer crashes. Open Chartink in your browser or run on a physical device."
                } else {
                    "Chartink WebView renderer stopped unexpectedly. Tap Retry or open Chartink in your browser."
                },
                initialUrl
            )
        } else {
            try {
                webView = createWebView(popup = false).also { wv ->
                    if (!prefs.getBoolean(KEY_CACHE_CLEARED_V4, false)) {
                        runCatching { wv.clearCache(true) }
                        prefs.edit().putBoolean(KEY_CACHE_CLEARED_V4, true).apply()
                    }
                    container.addView(wv, 0)
                    wv.setNetworkAvailable(network.online)
                    loadChartinkUrl(wv, initialUrl)
                }
            } catch (t: Throwable) {
                webView = null
                showError(
                    "Chartink WebView failed to initialize (${t.localizedMessage ?: "system WebView error"}). Tap Retry to reload.",
                    initialUrl
                )
            }
        }
        AtlasLiveAlertStore.initIfNeeded(context)
        controller.configureAutoRefresh(
            enabled = prefs.getBoolean(KEY_AUTO_REFRESH_ENABLED, true),
            intervalSeconds = prefs.getInt(KEY_AUTO_REFRESH_INTERVAL_SEC, Config.DEFAULT_REFRESH_INTERVAL_SEC),
            outsideMarketHours = prefs.getBoolean(KEY_AUTO_OUTSIDE_MARKET, false),
            triggerImmediately = false
        )
        if (shouldStayActiveInBackground()) {
            controller.onForeground()
        }
        publishState()
    }

    // ---- lifecycle hooks ---------------------------------------------------------------------

    private fun shouldStayActiveInBackground(): Boolean = false

    fun onScreenInteractiveChanged(interactive: Boolean) {
        screenInteractive = interactive
        handler.post {
            if (destroyed) return@post
            if (!interactive) {
                controller.onBackground()
                handler.removeCallbacks(statusTick)
                WebViewStabilityHelper.setPausedSafe(webView, paused = true, pauseJsTimers = true)
            } else if (activityResumed && (tabVisible || shouldStayActiveInBackground())) {
                WebViewStabilityHelper.setPausedSafe(webView, paused = false)
                controller.onForeground()
                if (tabVisible) {
                    handler.removeCallbacks(statusTick)
                    handler.post(statusTick)
                }
            }
            publishState()
        }
    }

    fun setTabVisible(visible: Boolean) {
        if (destroyed) return
        val changed = tabVisible != visible
        tabVisible = visible
        container.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        if (visible && activityResumed && screenInteractive) {
            WebViewStabilityHelper.setPausedSafe(webView, paused = false)
            controller.onForeground()
            handler.removeCallbacks(statusTick)
            handler.post(statusTick)
        } else {
            handler.removeCallbacks(statusTick)
            if (shouldStayActiveInBackground()) {
                // Keep persistent WebView and RefreshController active in memory during
                // market hours (09:00–15:30 IST, including pre-market) so live Atlas alerts fire
                // immediately even while viewing Screener, Portfolio, Sectors, or Watchlist.
                WebViewStabilityHelper.setPausedSafe(webView, paused = false)
                controller.onForeground()
            } else {
                controller.onBackground()
                WebViewStabilityHelper.setPausedSafe(webView, paused = true, pauseJsTimers = true)
            }
            if (changed) {
                runCatching { CookieManager.getInstance().flush() }
            }
        }
        publishState()
    }

    fun onActivityStart() {
        if (destroyed) return
        network.start()
        runCatching { webView?.setNetworkAvailable(network.online) }
        publishState()
    }

    fun onActivityResume() {
        if (destroyed) return
        activityResumed = true
        screenInteractive = com.example.GrowApplication.isScreenInteractive()
        if (screenInteractive && (tabVisible || shouldStayActiveInBackground())) {
            WebViewStabilityHelper.setPausedSafe(webView, paused = false)
            controller.onForeground()
            if (tabVisible) {
                handler.removeCallbacks(statusTick)
                handler.post(statusTick)
            }
        } else {
            controller.onBackground()
            WebViewStabilityHelper.setPausedSafe(webView, paused = true, pauseJsTimers = true)
        }
        publishState()
    }

    fun onActivityPause() {
        if (destroyed) return
        activityResumed = false
        controller.onBackground()
        handler.removeCallbacks(statusTick)
        WebViewStabilityHelper.setPausedSafe(webView, paused = true, pauseJsTimers = true)
        runCatching { CookieManager.getInstance().flush() }
        publishState()
    }

    fun onActivityStop() {
        if (destroyed) return
        network.stop()
        runCatching { CookieManager.getInstance().flush() }
    }

    fun isDestroyed(): Boolean = destroyed

    fun rebindActivityContext(
        activityContext: Context,
        onLaunchFileChooser: (Intent, ValueCallback<Array<Uri>>) -> Boolean,
        onOpenStockChart: (String) -> Unit
    ) {
        if (destroyed) return
        contextWrapper.baseContext = activityContext
        this.onLaunchFileChooser = onLaunchFileChooser
        this.onOpenStockChart = onOpenStockChart
        (container.parent as? ViewGroup)?.removeView(container)
    }

    fun detachFromParent() {
        if (destroyed) return
        handler.removeCallbacks(statusTick)
        (container.parent as? ViewGroup)?.removeView(container)
        runCatching { CookieManager.getInstance().flush() }
        // Release Activity reference to avoid leaks while keeping the live WebView intact in memory
        contextWrapper.baseContext = appContext
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        controller.onBackground()
        network.stop()
        runCatching { CookieManager.getInstance().flush() }
        popups.toList().forEach { (dialog, popupView) ->
            try { dialog.dismiss() } catch (_: Exception) {}
            WebViewStabilityHelper.destroyWebViewSafely(popupView)
        }
        popups.clear()
        runCatching { bridgeIoScope.cancel() }
        runCatching { webView?.removeJavascriptInterface(JS_BRIDGE_NAME) }
        runCatching { webView?.removeJavascriptInterface(ANDROID_BRIDGE_NAME) }
        WebViewStabilityHelper.setPausedSafe(webView, paused = false)
        WebViewStabilityHelper.destroyWebViewSafely(webView)
        webView = null
        container.removeAllViews()
    }

    // ---- RefreshController.Host --------------------------------------------------------------

    override fun isOnline(): Boolean = network.online

    override fun canAutoRefresh(): Boolean =
        !destroyed && activityResumed && screenInteractive && (tabVisible || shouldStayActiveInBackground()) &&
            loadError == null && !pageLoading &&
            popups.isEmpty() && UrlPolicy.isRefreshablePage(webView?.url)

    override fun onRefreshStateChanged() = publishState()

    private fun onNetworkChanged(online: Boolean) {
        if (destroyed) return
        webView?.setNetworkAvailable(online)
        if (online && loadError != null) {
            retry()
        } else {
            publishState()
        }
    }

    // ---- user actions ------------------------------------------------------------------------

    fun goBack(): Boolean {
        val wv = webView ?: return false
        return if (wv.canGoBack()) {
            wv.goBack()
            publishState()
            true
        } else {
            false
        }
    }

    fun goForward() {
        webView?.takeIf { it.canGoForward() }?.goForward()
        publishState()
    }

    fun goHome() {
        errorRecoveryAttempts = 0
        if (loadError != null) hideError()
        webView?.let { loadChartinkUrl(it, Config.HOME_URL) }
        publishState()
    }

    fun manualRefresh() {
        if (loadError != null) retry() else controller.refreshNow()
    }

    fun setAutoRefreshIntervalSec(seconds: Int) {
        val cleanSec = seconds.coerceIn(15, 60).let { s ->
            when {
                s <= 22 -> 15
                s <= 45 -> 30
                else -> 60
            }
        }
        prefs.edit()
            .putBoolean(KEY_AUTO_REFRESH_ENABLED, true)
            .putInt(KEY_AUTO_REFRESH_INTERVAL_SEC, cleanSec)
            .apply()
        controller.configureAutoRefresh(
            enabled = true,
            intervalSeconds = cleanSec,
            triggerImmediately = true
        )
    }

    fun setAutoRefreshEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_REFRESH_ENABLED, enabled).apply()
        controller.configureAutoRefresh(
            enabled = enabled,
            triggerImmediately = enabled
        )
    }

    fun setRunOutsideMarketHours(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_OUTSIDE_MARKET, enabled).apply()
        controller.configureAutoRefresh(
            outsideMarketHours = enabled,
            triggerImmediately = enabled && controller.autoRefreshEnabled
        )
        if (!tabVisible) {
            if (shouldStayActiveInBackground()) controller.onForeground() else controller.onBackground()
        }
    }

    fun setLiveAlertsEnabled(enabled: Boolean) {
        liveAlertsEnabled = enabled
        AtlasLiveAlertStore.setLiveAlertsEnabled(context, enabled)
        if (!tabVisible) {
            if (shouldStayActiveInBackground()) {
                runCatching { webView?.onResume() }
                controller.onForeground()
            } else {
                controller.onBackground()
            }
        }
        publishState()
    }

    fun toggleWidgetMute(widgetName: String) {
        AtlasLiveAlertStore.toggleWidgetMute(context, widgetName)
        publishState()
    }

    fun setInterceptStockLinks(enabled: Boolean) {
        interceptStockLinks = enabled
        prefs.edit().putBoolean(KEY_INTERCEPT_STOCK_LINKS, enabled).apply()
        val wv = webView
        if (wv != null && isVerifiedChartinkOrigin(wv.url)) {
            runCatching {
                wv.evaluateJavascript(PageScripts.setInterceptLinksScript(enabled), null)
            }
        }
        publishState()
    }

    private fun isVerifiedChartinkOrigin(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && UrlPolicy.isChartink(uri)
    }

    private fun injectGrowBridgeIfChartink(view: WebView, url: String?) {
        if (destroyed || !isVerifiedChartinkOrigin(url)) return
        val script = PageScripts.growBridgeScript(interceptStockLinks)
        runCatching { view.evaluateJavascript(script, null) }
        // Re-run once after async table hydration in case Chartink swaps the table container
        handler.postDelayed({
            if (destroyed || WebViewStabilityHelper.isWebViewDestroyed(view)) return@postDelayed
            if (isVerifiedChartinkOrigin(view.url)) {
                runCatching {
                    view.evaluateJavascript(PageScripts.growBridgeScript(interceptStockLinks), null)
                }
            }
        }, 900L)
    }

    /**
     * Strictly validated JS -> Native bridge for opening Chartink stock symbols in our native
     * Grow Chart screen and receiving live Atlas widget stock tables for real-time alert diffing.
     * Bound only to the main Chartink WebView (never popup windows).
     */
    private inner class GrowChartBridge {
        @JavascriptInterface
        fun openStockChart(rawSymbol: String?) {
            try {
                val cleaned = sanitizeTickerSymbol(rawSymbol) ?: return
                handler.post {
                    runCatching {
                        if (destroyed) return@runCatching
                        val activeUrl = webView?.url
                        if (!isVerifiedChartinkOrigin(activeUrl)) return@runCatching
                        onOpenStockChart(cleaned)
                    }
                }
            } catch (_: Throwable) {
                // Never allow uncaught exceptions to cross WebView JavascriptInterface boundary
            }
        }

        @JavascriptInterface
        fun onAtlasStocksExtracted(widgetName: String?, jsonStockList: String?) {
            try {
                val rawJson = jsonStockList?.takeIf { it.length <= 65_536 } ?: return
                val cleanWidget = widgetName
                    ?.replace(Regex("[\\r\\n\\t]+"), " ")
                    ?.trim()
                    ?.take(48)
                    .orEmpty()
                    .ifEmpty { "Atlas Widget" }
                val parsedSymbols = runCatching {
                    val arr = org.json.JSONArray(rawJson)
                    val out = ArrayList<String>(arr.length().coerceAtMost(400))
                    for (i in 0 until arr.length().coerceAtMost(400)) {
                        val sym = sanitizeTickerSymbol(arr.optString(i))
                        if (sym != null) out.add(sym)
                    }
                    out
                }.getOrElse { emptyList() }
                if (parsedSymbols.isEmpty()) return

                handler.post {
                    runCatching {
                        if (destroyed) return@runCatching
                        val activeUrl = webView?.url
                        if (!isVerifiedChartinkOrigin(activeUrl)) return@runCatching
                        val allowAlertsNow = controller.runOutsideMarketHours || calendar.isOpen()
                        AtlasLiveAlertStore.onAtlasStocksExtracted(
                            context = context,
                            widgetName = cleanWidget,
                            extractedTickers = parsedSymbols,
                            allowAlertsNow = allowAlertsNow
                        )
                    }
                }
            } catch (_: Throwable) {
                // Never crash live IST dashboard observer
            }
        }
    }

    /**
     * Ultra-low-latency Chartink DOM MutationObserver push bridge (`window.AndroidBridge.onLiveTick`).
     * Bound ONLY on the main Chartink WebView (never popups), validates HTTPS `chartink.com` origin,
     * sanitizes every symbol & numeric field, and dispatches updates strictly on [Dispatchers.IO].
     */
    private inner class AndroidLiveTickBridge {
        @JavascriptInterface
        fun onLiveTick(payloadJson: String?) {
            try {
                val raw = payloadJson?.takeIf { it.isNotBlank() && it.length <= 65_536 } ?: return
                val parsedTicks = ArrayList<LiveMarketTick>(32)
                val promotedSymbols = LinkedHashSet<String>(32)
                val now = System.currentTimeMillis()

                fun parseTickObject(obj: org.json.JSONObject?) {
                    if (obj == null) return
                    val cleanTicker = sanitizeTickerSymbol(obj.optString("symbol")) ?: return
                    promotedSymbols.add("$cleanTicker.NS")
                    val price = obj.optDouble("price", Double.NaN)
                    if (!price.isFinite() || price <= 0.0 || price > 1_000_000.0) return
                    val rawChange = obj.optDouble("changePct", Double.NaN)
                    val cleanChange = rawChange.takeIf { it.isFinite() && it in -100.0..500.0 }
                    if (cleanChange != null && kotlin.math.abs(price - kotlin.math.abs(cleanChange)) < 0.05) {
                        android.util.Log.w(
                            "ChartinkLiveTickBridge",
                            "Dropped suspected %change-as-price tick for $cleanTicker: price=$price changePct=$cleanChange"
                        )
                        return
                    }
                    val rawVol = obj.optLong("volume", -1L)
                    val cleanVol = rawVol.takeIf { it > 0L && it <= 10_000_000_000L }
                    parsedTicks.add(
                        LiveMarketTick(
                            symbol = "$cleanTicker.NS",
                            lastPrice = price,
                            changePercent = cleanChange,
                            volume = cleanVol,
                            timestampMillis = now,
                            source = "Chartink Live DOM"
                        )
                    )
                }

                val trimmed = raw.trim()
                if (trimmed.startsWith("[")) {
                    val arr = org.json.JSONArray(trimmed)
                    val limit = arr.length().coerceAtMost(120)
                    for (i in 0 until limit) {
                        parseTickObject(arr.optJSONObject(i))
                    }
                } else if (trimmed.startsWith("{")) {
                    parseTickObject(org.json.JSONObject(trimmed))
                } else {
                    return
                }

                if (parsedTicks.isEmpty() && promotedSymbols.isEmpty()) return

                handler.post {
                    runCatching {
                        if (destroyed) return@runCatching
                        if (!isVerifiedChartinkOrigin(webView?.url)) return@runCatching
                        bridgeIoScope.launch {
                            runCatching {
                                val hub = GrowApplication.from(appContext)?.marketDataHub
                                val repo = MarketRepository.getSharedInstance(appContext)
                                if (promotedSymbols.isNotEmpty()) {
                                    repo.promoteToFastLane(promotedSymbols)
                                }
                                if (parsedTicks.isNotEmpty()) {
                                    if (hub != null) {
                                        hub.ingestExternalLiveTicks(parsedTicks)
                                    } else {
                                        repo.ingestExternalLiveTicks(parsedTicks)
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Never allow uncaught exceptions across JavascriptInterface boundary
            }
        }

        @JavascriptInterface
        fun onLiveTick(
            rawSymbol: String?,
            rawPrice: String?,
            rawChangePct: String?,
            rawVolume: String?
        ) {
            try {
                val cleanTicker = sanitizeTickerSymbol(rawSymbol) ?: return
                val trimmedRawPrice = rawPrice?.trim().orEmpty()
                val looksLikePrice = trimmedRawPrice.isNotEmpty() &&
                    !trimmedRawPrice.contains('%') &&
                    !trimmedRawPrice.startsWith("+") &&
                    !trimmedRawPrice.startsWith("-")
                val price = if (looksLikePrice) {
                    trimmedRawPrice.replace(",", "").replace("₹", "").trim().toDoubleOrNull()
                } else {
                    null
                }
                val cleanChange = rawChangePct?.replace("%", "")?.replace(",", "")?.trim()?.toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it in -100.0..500.0 }
                val cleanVol = rawVolume?.replace(",", "")?.trim()?.toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it > 0.0 && it <= 10_000_000_000.0 }
                    ?.toLong()
                val priceMatchesChange = price != null && cleanChange != null &&
                    kotlin.math.abs(price - kotlin.math.abs(cleanChange)) < 0.05
                if (priceMatchesChange) {
                    android.util.Log.w(
                        "ChartinkLiveTickBridge",
                        "Dropped suspected %change-as-price tick for $cleanTicker: price=$price changePct=$cleanChange"
                    )
                }
                val tick = if (price != null && !priceMatchesChange && price.isFinite() && price > 0.0 && price <= 1_000_000.0) {
                    LiveMarketTick(
                        symbol = "$cleanTicker.NS",
                        lastPrice = price,
                        changePercent = cleanChange,
                        volume = cleanVol,
                        timestampMillis = System.currentTimeMillis(),
                        source = "Chartink Live DOM"
                    )
                } else {
                    null
                }

                handler.post {
                    runCatching {
                        if (destroyed) return@runCatching
                        if (!isVerifiedChartinkOrigin(webView?.url)) return@runCatching
                        bridgeIoScope.launch {
                            runCatching {
                                val hub = GrowApplication.from(appContext)?.marketDataHub
                                val repo = MarketRepository.getSharedInstance(appContext)
                                repo.promoteToFastLane(listOf("$cleanTicker.NS"))
                                if (tick != null) {
                                    if (hub != null) {
                                        hub.ingestExternalLiveTicks(listOf(tick))
                                    } else {
                                        repo.ingestExternalLiveTicks(listOf(tick))
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Never allow uncaught exceptions across JavascriptInterface boundary
            }
        }
    }

    fun retry() {
        errorRecoveryAttempts = 0
        val wv = webView
        if (wv == null) {
            val target = failedUrl ?: prefs.getString(KEY_LAST_DASHBOARD, null) ?: Config.HOME_URL
            if (WebViewStabilityHelper.shouldAvoidHeavyExternalWebView()) {
                showError(
                    "Embedded Chartink WebView is paused in emulator safe mode to prevent Chromium renderer crashes. Open Chartink in your browser or run on a physical device.",
                    target
                )
                return
            }
            WebViewStabilityHelper.resetSurfaceCrashState(WebViewSurface.CHARTINK_SCREENER)
            renderRecoveryCount = 0
            hideError()
            try {
                webView = createWebView(popup = false).also {
                    container.addView(it, 0)
                    it.setNetworkAvailable(network.online)
                    loadChartinkUrl(it, target)
                }
                publishState()
            } catch (t: Throwable) {
                webView = null
                showError(
                    "Chartink WebView failed to initialize (${t.localizedMessage ?: "system WebView error"}). Tap Retry to reload.",
                    target
                )
            }
            return
        }
        hideError()
        val target = failedUrl
        if (target != null) loadChartinkUrl(wv, target) else wv.reload()
        publishState()
    }

    // ---- state formatting --------------------------------------------------------------------

    private fun connState(): ChartinkConnState = when {
        !network.online -> ChartinkConnState.OFFLINE
        loadError != null -> ChartinkConnState.UNREACHABLE
        controller.refreshing -> ChartinkConnState.REFRESHING
        controller.isDataDelayed() -> ChartinkConnState.DELAYED
        else -> ChartinkConnState.CONNECTED
    }

    private fun publishState() {
        if (destroyed) return
        val state = connState()
        val now = System.currentTimeMillis()
        val ts = controller.dataTimestamp
        // Prefer the timestamp the page itself displays; otherwise state plainly that it is app sync time.
        val updated = when {
            ts != null -> "Data " + TimestampParser.label(ts, now)
            controller.lastSyncMs > 0L -> "Synced " + DateFormat.getTimeInstance(DateFormat.MEDIUM).apply {
                timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
            }.format(Date(controller.lastSyncMs))
            else -> null
        }
        val detail = listOfNotNull(updated, controller.autoLabel()).joinToString("  ·  ")
        val wv = webView
        _uiState.value = ChartinkUiSnapshot(
            connState = state,
            statusDetail = detail,
            canGoBack = wv?.canGoBack() == true,
            canGoForward = wv?.canGoForward() == true,
            pageLoading = pageLoading,
            loadProgress = loadProgress,
            loadError = loadError,
            currentUrl = wv?.url ?: Config.HOME_URL,
            autoRefreshEnabled = controller.autoRefreshEnabled,
            autoRefreshIntervalSec = controller.intervalSeconds,
            runOutsideMarketHours = controller.runOutsideMarketHours,
            interceptStockLinks = interceptStockLinks,
            liveAlertsEnabled = liveAlertsEnabled,
        )
    }

    private fun showError(message: String, url: String?) {
        loadError = message
        failedUrl = url ?: failedUrl
        pageLoading = false
        loadProgress = 0
        controller.onLoadFailed()
        publishState()
    }

    private fun hideError() {
        loadError = null
        publishState()
    }

    // ---- navigation & external links ---------------------------------------------------------

    private fun openExternal(uri: Uri) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show()
        }
    }

    /** true = handled here (do not load in the WebView). */
    private fun handleNavigation(uri: Uri): Boolean {
        return when (uri.scheme?.lowercase()) {
            "http", "https" -> when {
                !UrlPolicy.isInApp(uri) -> {
                    openExternal(uri)
                    true
                }
                uri.scheme == "http" -> {
                    webView?.let { loadChartinkUrl(it, UrlPolicy.upgradeToHttps(uri).toString()) }
                    true
                }
                else -> false
            }
            "about", "blob", "data", "javascript" -> false
            "tel", "mailto", "sms", "geo" -> {
                openExternal(uri)
                true
            }
            else -> true // file:, content:, intent:, custom schemes are blocked
        }
    }

    private fun saveLastDashboard(url: String?) {
        if (UrlPolicy.isDashboard(url)) {
            prefs.edit().putString(KEY_LAST_DASHBOARD, url).apply()
        }
    }

    private fun isActivityFinishing(): Boolean {
        var current: Context? = contextWrapper.baseContext
        while (current is android.content.ContextWrapper && current !is Activity) {
            current = current.baseContext
        }
        val act = current as? Activity ?: return true
        return act.isFinishing || act.isDestroyed
    }

    // ---- WebView creation --------------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createWebView(popup: Boolean): WebView {
        val wv = WebView(context)
        wv.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        wv.setBackgroundColor(Color.WHITE)

        // Apply GPU compositor + renderer priority stability first, then exact reference security settings.
        WebViewStabilityHelper.applyStableWebViewConfig(wv)

        val isEmulator = WebViewStabilityHelper.shouldAvoidHeavyExternalWebView()
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = false     // only user-gesture popups
            setSupportMultipleWindows(!isEmulator)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isEmulator) {
                safeBrowsingEnabled = true
            }
            // Use clean Android Mobile Chrome browser identity so Chartink renders its native
            // mobile-responsive layout cleanly without triggering WebView blocks:
            val rawUa = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull() ?: userAgentString
            val mobileChromeUa = buildMobileChromeUserAgent(rawUa)
            userAgentString = mobileChromeUa
            resolvedChromeUa = mobileChromeUa
            resolvedSecChUa = buildSecChUaHeader(mobileChromeUa)

            // Suppress Android WebView's automatic "X-Requested-With: <packageName>" header when supported.
            runCatching {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                    WebSettingsCompat.setRequestedWithHeaderOriginAllowList(this, emptySet())
                }
            }

            // Replace "Android WebView" in Sec-CH-UA / navigator.userAgentData with Mobile Chrome metadata.
            runCatching {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                    WebSettingsCompat.setUserAgentMetadata(this, buildMobileChromeUserAgentMetadata(mobileChromeUa))
                }
            }

            // Native responsive mobile layout with manual pinch-to-zoom enabled.
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }
        wv.setDownloadListener { url, ua, cd, mime, _ -> startDownload(url, ua, cd, mime) }

        if (popup) {
            wv.webViewClient = PopupClient()
            wv.webChromeClient = PopupChrome()
        } else {
            wv.addJavascriptInterface(GrowChartBridge(), JS_BRIDGE_NAME)
            wv.addJavascriptInterface(AndroidLiveTickBridge(), ANDROID_BRIDGE_NAME)
            wv.webViewClient = MainClient()
            wv.webChromeClient = MainChrome()
            val slop = ViewConfiguration.get(context).scaledTouchSlop
            wv.setOnTouchListener { _, ev ->
                // A tap (not a scroll) means the user changed page state.
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = ev.x
                        downY = ev.y
                    }
                    MotionEvent.ACTION_UP -> {
                        if (abs(ev.x - downX) < slop && abs(ev.y - downY) < slop) {
                            controller.markInteracted()
                        }
                    }
                }
                false
            }
        }
        return wv
    }

    // ---- WebViewClients ----------------------------------------------------------------------

    private open inner class BaseClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            if (request.isForMainFrame) handleNavigation(request.url) else false

        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest
        ): WebResourceResponse? {
            val uri = request.url ?: return super.shouldInterceptRequest(view, request)
            val urlStr = uri.toString()
            if (!request.isForMainFrame &&
                WebViewStabilityHelper.shouldBlockAdOrTrackerUrl(urlStr)
            ) {
                return WebViewStabilityHelper.emptyNoContentResponse()
            }
            val method = request.method?.uppercase(Locale.ROOT) ?: "GET"
            if (uri.scheme.equals("https", ignoreCase = true) &&
                UrlPolicy.isChartink(uri) &&
                (method == "GET" || method == "HEAD")
            ) {
                fetchChartinkWithoutWebViewHeaders(view, request, method)?.let { return it }
            }
            return super.shouldInterceptRequest(view, request)
        }

        // Never bypass certificate validation.
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            onSecureFail(error.url)
        }

        open fun onSecureFail(url: String?) {}
    }

    private inner class MainClient : BaseClient() {
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            pageLoading = true
            receivedHttpErrorOnCurrentLoad = false
            loadProgress = 12
            if (loadError != null) loadError = null
            publishState()
        }

        override fun onPageFinished(view: WebView, url: String?) {
            pageLoading = false
            loadProgress = 100
            saveLastDashboard(url)
            runCatching { CookieManager.getInstance().flush() }
            if (loadError == null && !receivedHttpErrorOnCurrentLoad) {
                errorRecoveryAttempts = 0
                controller.onPageLoaded()
                injectGrowBridgeIfChartink(view, url)
            }
            publishState()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            saveLastDashboard(url)
            publishState()
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse
        ) {
            if (!request.isForMainFrame) return
            val statusCode = errorResponse.statusCode
            if (statusCode == 403) {
                receivedHttpErrorOnCurrentLoad = true
                val targetUrl = request.url?.toString() ?: Config.HOME_URL
                if (attemptFreshConnectionRecovery(view, targetUrl)) return
                showError(
                    "Chartink returned HTTP 403 Forbidden. Tap Retry to try a fresh connection.",
                    targetUrl,
                )
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val desc = error.description?.toString().orEmpty()
            if (desc.contains("ERR_ABORTED")) return // navigation handed off / superseded
            val targetUrl = request.url.toString()
            if (network.online && attemptFreshConnectionRecovery(view, targetUrl)) return
            showError(
                if (network.online) "Chartink didn't respond ($desc). Check your connection and try again."
                else "You're offline. The page will reload when the connection returns.",
                targetUrl,
            )
        }

        override fun onSecureFail(url: String?) =
            showError("A secure connection to Chartink could not be established, so the page was not loaded.", url)

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (destroyed) {
                WebViewStabilityHelper.destroyWebViewSafely(view, isRendererAlreadyDead = true)
                return true
            }
            val last = runCatching { view.url }.getOrNull()
                ?: prefs.getString(KEY_LAST_DASHBOARD, null)
                ?: Config.HOME_URL
            WebViewStabilityHelper.destroyWebViewSafely(view, isRendererAlreadyDead = true)
            if (webView === view) {
                webView = null
            }
            val recoveryAction = WebViewStabilityHelper.recordSurfaceCrash(
                surface = WebViewSurface.CHARTINK_SCREENER,
                isAppInForeground = activityResumed && screenInteractive
            )
            val allowAutoRespawn = !WebViewStabilityHelper.shouldAvoidHeavyExternalWebView() &&
                recoveryAction == WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK &&
                renderRecoveryCount < MAX_RENDER_RECOVERIES
            if (allowAutoRespawn) {
                renderRecoveryCount++
                try {
                    webView = createWebView(popup = false).also {
                        container.addView(it, 0)
                        it.setNetworkAvailable(network.online)
                        loadChartinkUrl(it, last)
                    }
                    publishState()
                } catch (_: Throwable) {
                    webView = null
                    showError("Chartink renderer stopped unexpectedly. Tap Retry to reload.", last)
                }
            } else {
                showError("Chartink renderer stopped unexpectedly. Tap Retry or open Chartink in your browser.", last)
            }
            return true
        }
    }

    private inner class PopupClient : BaseClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val uri = request.url
            // Inside a popup (checkout / sign-in windows) any https page may load, other schemes are handled as usual.
            return if (uri.scheme == "https") false else handleNavigation(uri)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            WebViewStabilityHelper.destroyWebViewSafely(view, isRendererAlreadyDead = true)
            popups.firstOrNull { it.second === view }?.first?.dismiss()
            return true
        }
    }

    // ---- WebChromeClients --------------------------------------------------------------------

    private open inner class BaseChrome : WebChromeClient() {
        private fun dialogTitle(url: String?) = Uri.parse(url ?: "").host ?: "Chartink"

        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            if (isActivityFinishing()) {
                result.cancel()
                return true
            }
            AlertDialog.Builder(context)
                .setTitle(dialogTitle(url))
                .setMessage(message)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }

        override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            if (isActivityFinishing()) {
                result.cancel()
                return true
            }
            AlertDialog.Builder(context)
                .setTitle(dialogTitle(url))
                .setMessage(message)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }

        override fun onJsPrompt(
            view: WebView,
            url: String?,
            message: String?,
            defaultValue: String?,
            result: JsPromptResult
        ): Boolean {
            if (isActivityFinishing()) {
                result.cancel()
                return true
            }
            val input = EditText(context).apply { setText(defaultValue) }
            AlertDialog.Builder(context)
                .setTitle(dialogTitle(url))
                .setMessage(message)
                .setView(input)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm(input.text.toString()) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }

        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams
        ): Boolean {
            return try {
                onLaunchFileChooser(params.createIntent(), callback)
            } catch (_: Exception) {
                callback.onReceiveValue(null)
                false
            }
        }
    }

    private inner class MainChrome : BaseChrome() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            loadProgress = newProgress
            if (newProgress >= 100) {
                pageLoading = false
            }
            publishState()
        }

        // Popups (e.g. payment / sign-in windows) open in an in-app dialog so window.opener keeps working.
        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message
        ): Boolean {
            if (!isUserGesture || isActivityFinishing() || WebViewStabilityHelper.shouldAvoidHeavyExternalWebView()) return false
            val popupView = createWebView(popup = true)
            val dlg = Dialog(context, android.R.style.Theme_DeviceDefault_Light_NoActionBar)
            dlg.setContentView(FrameLayout(context).apply { addView(popupView) })
            val entry = Pair(dlg, popupView)
            dlg.setOnDismissListener {
                popups.remove(entry)
                WebViewStabilityHelper.destroyWebViewSafely(popupView)
                publishState()
            }
            dlg.setOnKeyListener { d, key, ev ->
                if (key == KeyEvent.KEYCODE_BACK && ev.action == KeyEvent.ACTION_UP) {
                    if (popupView.canGoBack()) popupView.goBack() else d.dismiss()
                    true
                } else {
                    false
                }
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = popupView
            resultMsg.sendToTarget()
            popups += entry
            dlg.show()
            publishState()
            return true
        }
    }

    private inner class PopupChrome : BaseChrome() {
        override fun onCloseWindow(window: WebView) {
            popups.firstOrNull { it.second === window }?.first?.dismiss()
        }
    }

    // ---- downloads ---------------------------------------------------------------------------

    private fun startDownload(url: String, ua: String?, contentDisposition: String?, mime: String?) {
        if (!url.startsWith("http")) {
            Toast.makeText(context, "This kind of download isn't supported in the app", Toast.LENGTH_LONG).show()
            return
        }
        // On API < 29 avoid broad storage permission; hand off cleanly to external browser.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            openExternal(Uri.parse(url))
            return
        }
        val name = URLUtil.guessFileName(url, contentDisposition, mime)
        val req = DownloadManager.Request(Uri.parse(url)).apply {
            CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
            ua?.let { addRequestHeader("User-Agent", it) }
            mime?.let { setMimeType(it) }
            setTitle(name)
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
        }
        try {
            val dm = context.getSystemService(DownloadManager::class.java)
            dm?.enqueue(req)
            Toast.makeText(context, "Downloading $name", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun fetchChartinkWithoutWebViewHeaders(
        view: WebView,
        webRequest: WebResourceRequest,
        method: String
    ): WebResourceResponse? {
        var currentUrl = webRequest.url?.toString() ?: return null
        return try {
            val cookieManager = CookieManager.getInstance()
            var hops = 0
            while (hops < 5) {
                hops++
                val reqBuilder = Request.Builder().url(currentUrl)
                if (method == "HEAD") reqBuilder.head() else reqBuilder.get()

                var hasAccept = false
                var hasAcceptLang = false
                if (hops == 1) {
                    webRequest.requestHeaders?.forEach { (key, value) ->
                        if (key.isNullOrBlank() || value == null) return@forEach
                        val low = key.lowercase(Locale.ROOT)
                        when {
                            // Drop WebView's package-name X-Requested-With, but preserve genuine JS XMLHttpRequest calls.
                            low == "x-requested-with" -> {
                                if (value.equals("XMLHttpRequest", ignoreCase = true)) {
                                    reqBuilder.header("X-Requested-With", "XMLHttpRequest")
                                }
                            }
                            // Let OkHttp negotiate gzip/decompression and host framing cleanly.
                            low == "accept-encoding" || low == "host" || low == "content-length" || low == "connection" -> Unit
                            // Always send clean Chrome UA & Client Hints instead of Android WebView tokens.
                            low == "user-agent" || low == "sec-ch-ua" || low == "sec-ch-ua-full-version-list" -> Unit
                            // Avoid stale 304 cached block responses on main-frame document navigations.
                            webRequest.isForMainFrame && (low == "if-none-match" || low == "if-modified-since") -> Unit
                            else -> {
                                if (low == "accept") hasAccept = true
                                if (low == "accept-language") hasAcceptLang = true
                                reqBuilder.header(key, value)
                            }
                        }
                    }
                }

                reqBuilder.header("User-Agent", resolvedChromeUa)
                reqBuilder.header("Sec-CH-UA", resolvedSecChUa)
                reqBuilder.header("Sec-CH-UA-Mobile", "?1")
                reqBuilder.header("Sec-CH-UA-Platform", "\"Android\"")
                if (!hasAccept) {
                    reqBuilder.header(
                        "Accept",
                        if (webRequest.isForMainFrame) {
                            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
                        } else {
                            "*/*"
                        }
                    )
                }
                if (!hasAcceptLang) {
                    reqBuilder.header("Accept-Language", Locale.getDefault().toLanguageTag() + ",en-US;q=0.9,en;q=0.8")
                }

                val cookies = cookieManager.getCookie(currentUrl)
                if (!cookies.isNullOrBlank()) {
                    reqBuilder.header("Cookie", cookies)
                }

                var redirectTarget: String? = null
                val builtResponse: WebResourceResponse? = chartinkHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                    val responseUrl = response.request.url.toString()

                    val setCookies = response.headers("Set-Cookie")
                    if (setCookies.isNotEmpty()) {
                        for (cookie in setCookies) {
                            cookieManager.setCookie(responseUrl, cookie)
                        }
                        cookieManager.flush()
                    }

                    val statusCode = response.code

                    // Android WebResourceResponse rejects 3xx status codes (throws IllegalArgumentException).
                    // Sync cookies above, then follow redirects cleanly.
                    if (statusCode in 300..399) {
                        val location = response.header("Location")
                        val resolvedTarget = location?.let { response.request.url.resolve(it)?.toString() }
                        if (resolvedTarget == null) return null
                        if (webRequest.isForMainFrame) {
                            handler.post {
                                if (destroyed || WebViewStabilityHelper.isWebViewDestroyed(view)) return@post
                                val targetUri = Uri.parse(resolvedTarget)
                                if (view === webView && handleNavigation(targetUri)) return@post
                                loadChartinkUrl(view, resolvedTarget)
                            }
                            return@use WebResourceResponse(
                                "text/html",
                                "UTF-8",
                                200,
                                "OK",
                                emptyMap(),
                                ByteArrayInputStream(ByteArray(0))
                            )
                        } else {
                            redirectTarget = resolvedTarget
                            return@use null
                        }
                    }

                    if (statusCode !in 100..599) {
                        return null
                    }

                    val rawContentType = response.header("Content-Type").orEmpty()
                    val mimeType = rawContentType.substringBefore(';').trim().ifEmpty {
                        if (webRequest.isForMainFrame) "text/html" else "application/octet-stream"
                    }
                    val charset = parseCharset(rawContentType) ?: "UTF-8"
                    val reasonPhrase = httpReasonPhrase(statusCode, response.message)

                    val responseHeaders = LinkedHashMap<String, String>()
                    val headers = response.headers
                    for (i in 0 until headers.size) {
                        val name = headers.name(i)
                        val low = name.lowercase(Locale.ROOT)
                        if (low == "content-encoding" ||
                            low == "content-length" ||
                            low == "transfer-encoding" ||
                            low == "set-cookie" ||
                            low == "connection"
                        ) {
                            continue
                        }
                        responseHeaders[name] = headers.value(i)
                    }

                    val noBody = method == "HEAD" || statusCode == 204
                    val bodyBytes = if (noBody) {
                        ByteArray(0)
                    } else {
                        response.body?.use { it.bytes() } ?: ByteArray(0)
                    }

                    WebResourceResponse(
                        mimeType,
                        charset,
                        statusCode,
                        reasonPhrase,
                        responseHeaders,
                        ByteArrayInputStream(bodyBytes)
                    )
                }

                if (redirectTarget != null) {
                    currentUrl = redirectTarget!!
                    continue
                }
                if (builtResponse != null) {
                    return builtResponse
                }
            }
            null
        } catch (_: Exception) {
            // Fall back to WebView's native path on network/TLS failure so onReceivedError / onReceivedSslError fires cleanly.
            null
        }
    }

    /**
     * Bounded recovery for HTTP 403 or main-frame loading errors: clears WebView cache and cookies
     * and forces a fresh connection attempt once per load cycle so stale/blocked state recovers
     * automatically without causing infinite reload loops.
     */
    private fun attemptFreshConnectionRecovery(view: WebView, targetUrl: String): Boolean {
        if (destroyed || !network.online || errorRecoveryAttempts >= MAX_ERROR_RECOVERIES) return false
        errorRecoveryAttempts++
        failedUrl = targetUrl
        pageLoading = true
        loadProgress = 15
        publishState()

        runCatching {
            view.stopLoading()
            view.clearCache(true)
        }
        // Preserve persistent login cookies (e.g., Chartink Premium session) while retrying cleanly.
        handler.post {
            if (destroyed || WebViewStabilityHelper.isWebViewDestroyed(view)) return@post
            loadChartinkUrl(view, targetUrl)
        }
        return true
    }

    private fun loadChartinkUrl(wv: WebView, url: String) {
        val headerAllowListSupported = runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)
        }.getOrDefault(false)
        if (headerAllowListSupported) {
            wv.loadUrl(url)
        } else {
            wv.loadUrl(url, mapOf("X-Requested-With" to ""))
        }
    }

    private companion object {
        const val PREFS_NAME = "chatink"
        const val KEY_LAST_DASHBOARD = "last_dashboard_url"
        const val KEY_CACHE_CLEARED_V4 = "cache_cleared_v4"
        const val KEY_AUTO_REFRESH_ENABLED = "auto_refresh_enabled"
        const val KEY_AUTO_REFRESH_INTERVAL_SEC = "auto_refresh_interval_sec"
        const val KEY_AUTO_OUTSIDE_MARKET = "auto_refresh_outside_market"
        const val KEY_INTERCEPT_STOCK_LINKS = "intercept_stock_links"
        const val JS_BRIDGE_NAME = "GrowChartBridge"
        const val ANDROID_BRIDGE_NAME = "AndroidBridge"
        const val STATUS_TICK_INTERVAL_MS = 5_000L
        const val MAX_RENDER_RECOVERIES = 2
        const val MAX_ERROR_RECOVERIES = 1
        const val FALLBACK_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        val CHROME_VERSION_REGEX = Regex("""Chrome/(\d+(?:\.\d+){1,3})""")
        val CHARSET_REGEX = Regex("""charset\s*=\s*"?([^";\s]+)"?""", RegexOption.IGNORE_CASE)
        val TICKER_ALLOWLIST_REGEX = Regex("""^[A-Z0-9&-]{1,20}$""")

        fun sanitizeTickerSymbol(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw.trim()
                .removePrefix("NSE:")
                .removePrefix("BSE:")
                .removePrefix("nse:")
                .removePrefix("bse:")
                .substringBefore('.')
                .trim()
                .uppercase(Locale.US)
            return cleaned.takeIf { TICKER_ALLOWLIST_REGEX.matches(it) }
        }

        fun parseCharset(contentType: String): String? =
            CHARSET_REGEX.find(contentType)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }

        fun httpReasonPhrase(code: Int, raw: String?): String {
            if (!raw.isNullOrBlank()) return raw.trim()
            return when (code) {
                200 -> "OK"
                201 -> "Created"
                204 -> "No Content"
                206 -> "Partial Content"
                301 -> "Moved Permanently"
                302 -> "Found"
                303 -> "See Other"
                304 -> "Not Modified"
                307 -> "Temporary Redirect"
                308 -> "Permanent Redirect"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                403 -> "Forbidden"
                404 -> "Not Found"
                429 -> "Too Many Requests"
                500 -> "Internal Server Error"
                502 -> "Bad Gateway"
                503 -> "Service Unavailable"
                else -> "OK"
            }
        }

        fun buildSecChUaHeader(chromeUa: String): String {
            val fullVersion = CHROME_VERSION_REGEX.find(chromeUa)?.groupValues?.getOrNull(1) ?: "131.0.0.0"
            val major = fullVersion.substringBefore('.').ifBlank { "131" }
            return "\"Google Chrome\";v=\"$major\", \"Chromium\";v=\"$major\", \"Not_A Brand\";v=\"24\""
        }

        fun buildMobileChromeUserAgent(rawUa: String?): String {
            val base = rawUa?.trim().orEmpty()
            if (base.isBlank()) return FALLBACK_CHROME_UA
            val cleaned = base
                .replace(Regex(""";\s*wv\)"""), ")")
                .replace(Regex("""\bVersion/\d+(?:\.\d+)*\s*"""), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
            return if (cleaned.contains("Chrome/", ignoreCase = true) && cleaned.contains("Mobile", ignoreCase = true)) {
                cleaned
            } else {
                val chromeVer = CHROME_VERSION_REGEX.find(base)?.groupValues?.getOrNull(1) ?: "131.0.0.0"
                "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVer Mobile Safari/537.36"
            }
        }

        fun buildMobileChromeUserAgentMetadata(chromeUa: String): UserAgentMetadata {
            val fullVersion = CHROME_VERSION_REGEX.find(chromeUa)?.groupValues?.getOrNull(1) ?: "131.0.0.0"
            val majorVersion = fullVersion.substringBefore('.').ifBlank { "131" }
            val brands = listOf(
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Google Chrome")
                    .setMajorVersion(majorVersion)
                    .setFullVersion(fullVersion)
                    .build(),
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Chromium")
                    .setMajorVersion(majorVersion)
                    .setFullVersion(fullVersion)
                    .build(),
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Not_A Brand")
                    .setMajorVersion("24")
                    .setFullVersion("24.0.0.0")
                    .build()
            )
            return UserAgentMetadata.Builder()
                .setBrandVersionList(brands)
                .setFullVersion(fullVersion)
                .setPlatform("Android")
                .setPlatformVersion("${Build.VERSION.RELEASE ?: "14"}.0.0")
                .setArchitecture("")
                .setBitness(0)
                .setModel(Build.MODEL ?: "")
                .setMobile(true)
                .build()
        }

        fun loadMarketCalendar(context: Context): MarketCalendar {
            return try {
                val rawText = context.resources
                    .openRawResource(R.raw.market_calendar)
                    .bufferedReader()
                    .use { it.readText() }
                MarketCalendar.parse(rawText)
            } catch (_: Exception) {
                MarketCalendar.parse("")
            }
        }
    }
}
