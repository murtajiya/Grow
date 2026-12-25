package com.example.chartink

import android.os.Handler
import android.os.Looper
import android.webkit.WebView

/**
 * Drives the 30 s auto refresh and the manual refresh button.
 *
 * Strategy (in order):
 *  1. PARTIAL  - click Chartink's own visible widget refresh buttons, so the site re-fetches its data
 *                itself (no page reload; scroll, filters, sorting and session are untouched).
 *  2. FALLBACK - if the page has no such buttons, reload the dashboard and restore the scroll position.
 *                A reload resets in-page UI state (e.g. a sort you tapped), so AUTOMATIC fallback reloads
 *                only run while the page is untouched since it loaded; after you interact, auto refresh
 *                pauses until you press Refresh yourself.
 *
 * Guards: foreground only, NSE session open, online, dashboard visible, one cycle at a time,
 * and never while the user is typing in a field or a dialog is open.
 */
class RefreshController(
    private val calendar: MarketCalendar,
    private val host: Host,
) {
    interface Host {
        val webView: WebView?
        fun isOnline(): Boolean

        /** Dashboard is the current page, fully loaded, visible, with no error overlay or popup. */
        fun canAutoRefresh(): Boolean
        fun onRefreshStateChanged()
    }

    enum class Mode { UNKNOWN, PARTIAL, FALLBACK }

    private val handler = Handler(Looper.getMainLooper())
    private var foreground = false
    private var generation = 0
    private var reloadInFlight = false
    private var pendingScroll: IntArray? = null

    var refreshing = false
        private set
    var mode = Mode.UNKNOWN
        private set
    var lastSyncMs = 0L
        private set
    var dataTimestamp: TimestampParser.Parsed? = null
        private set
    var userInteracted = false
        private set
    var autoRefreshEnabled = true
        private set
    var intervalMs = Config.REFRESH_INTERVAL_MS
        private set
    var runOutsideMarketHours = false
        private set

    val intervalSeconds: Int
        get() = (intervalMs / 1_000L).toInt()

    private val tick = object : Runnable {
        override fun run() {
            if (!foreground) return
            autoTick()
            handler.postDelayed(this, intervalMs)
        }
    }

    // ---- configuration -----------------------------------------------------------------------

    fun configureAutoRefresh(
        enabled: Boolean = autoRefreshEnabled,
        intervalSeconds: Int = this.intervalSeconds,
        outsideMarketHours: Boolean = runOutsideMarketHours,
        triggerImmediately: Boolean = false
    ) {
        val clampedMs = (intervalSeconds * 1_000L).coerceAtLeast(Config.MIN_REFRESH_INTERVAL_MS)
        autoRefreshEnabled = enabled
        intervalMs = clampedMs
        runOutsideMarketHours = outsideMarketHours
        if (foreground) {
            handler.removeCallbacks(tick)
            if (autoRefreshEnabled) {
                if (triggerImmediately && !refreshing && isSessionEligible() && host.isOnline() && host.canAutoRefresh()) {
                    refresh(manual = false)
                }
                handler.postDelayed(tick, intervalMs)
            }
        }
        host.onRefreshStateChanged()
    }

    private fun isSessionEligible(): Boolean = runOutsideMarketHours || calendar.isOpen()

    // ---- lifecycle ---------------------------------------------------------------------------

    fun onForeground() {
        foreground = true
        handler.removeCallbacks(tick)
        if (!autoRefreshEnabled) return
        val sinceSync = if (lastSyncMs == 0L) 0L else System.currentTimeMillis() - lastSyncMs
        handler.postDelayed(tick, (intervalMs - sinceSync).coerceIn(1_000L, intervalMs))
    }

    /** Stops all timers and abandons any in-flight cycle (nothing runs while backgrounded). */
    fun onBackground() {
        foreground = false
        generation++
        handler.removeCallbacksAndMessages(null)
        reloadInFlight = false
        if (refreshing) {
            refreshing = false
            host.onRefreshStateChanged()
        }
    }

    fun markInteracted() {
        userInteracted = true
    }

    /** The page failed to load (offline / server / TLS): end the cycle instead of waiting for the timeout. */
    fun onLoadFailed() {
        reloadInFlight = false
        pendingScroll = null
        if (refreshing) finishCycle(generation, success = false)
    }

    fun isDataDelayed(nowMs: Long = System.currentTimeMillis()): Boolean {
        val ts = dataTimestamp ?: return false
        return calendar.isOpenAt(nowMs) && nowMs - ts.epochMs > Config.DELAYED_AFTER_MS
    }

    /** Called from WebViewClient.onPageFinished for the main frame. */
    fun onPageLoaded() {
        userInteracted = false
        lastSyncMs = System.currentTimeMillis()
        if (reloadInFlight) {
            reloadInFlight = false
            restoreScroll(generation)
            finishCycle(generation, success = true)
        }
        // Widgets load asynchronously after onPageFinished, so look for a timestamp twice.
        val gen = generation
        handler.postDelayed({ if (gen == generation) captureTimestamp(null) }, 2_000)
        handler.postDelayed({ if (gen == generation) captureTimestamp(null) }, 6_000)
        host.onRefreshStateChanged()
    }

    // ---- refresh -----------------------------------------------------------------------------

    fun refreshNow() = refresh(manual = true)

    private fun autoTick() {
        if (!autoRefreshEnabled) return
        if (refreshing) return
        if (!isSessionEligible()) return
        if (!host.isOnline()) return
        if (!host.canAutoRefresh()) return
        // Avoid back-to-back refreshes if a page load or manual refresh just completed.
        val minSpacingMs = (intervalMs * 2 / 3).coerceAtLeast(3_000L)
        if (System.currentTimeMillis() - lastSyncMs < minSpacingMs) return
        refresh(manual = false)
    }

    private fun refresh(manual: Boolean) {
        val wv = host.webView ?: return
        if (refreshing) return                       // never overlap requests
        if (!host.isOnline()) {
            host.onRefreshStateChanged()
            return
        }

        val gen = ++generation
        if (!UrlPolicy.isRefreshablePage(wv.url)) {
            if (manual) startReload(wv, gen)         // other pages: a plain reload on explicit request
            return
        }
        setRefreshing(true)
        armTimeout(gen)
        wv.evaluateJavascript(PageScripts.refreshStart(force = manual)) { raw ->
            if (gen != generation) return@evaluateJavascript
            when (PageScripts.parseObject(raw)?.optString("status")) {
                "CLICKED" -> {
                    mode = Mode.PARTIAL
                    poll(gen, System.currentTimeMillis())
                }
                "NONE" -> {
                    mode = Mode.FALLBACK
                    // Never auto-reload the whole page (saves massive mobile data);
                    // only manual refresh triggers a full reload.
                    if (manual) startReload(wv, gen) else finishCycle(gen, success = false)
                }
                else -> finishCycle(gen, success = false) // BUSY, ERROR or page not ready: skip this cycle
            }
        }
    }

    private fun poll(gen: Int, startedAt: Long) {
        handler.postDelayed({
            if (gen != generation) return@postDelayed
            val wv = host.webView ?: return@postDelayed finishCycle(gen, false)
            wv.evaluateJavascript(PageScripts.poll()) { raw ->
                if (gen != generation) return@evaluateJavascript
                val done = PageScripts.parseObject(raw)?.optBoolean("done", true) ?: true
                if (done || System.currentTimeMillis() - startedAt > Config.REFRESH_TIMEOUT_MS) finishCycle(gen, true)
                else poll(gen, startedAt)
            }
        }, 250)
    }

    private fun startReload(wv: WebView, gen: Int) {
        pendingScroll = intArrayOf(wv.scrollX, wv.scrollY)
        reloadInFlight = true
        setRefreshing(true)
        armTimeout(gen)
        wv.reload()
    }

    /** Re-apply the scroll position a few times: dashboard content renders after onPageFinished. */
    private fun restoreScroll(gen: Int) {
        val target = pendingScroll ?: return
        pendingScroll = null
        for (delay in longArrayOf(0, 350, 900, 1_800)) {
            handler.postDelayed({
                val wv = host.webView
                if (gen == generation && wv != null && wv.scrollY == 0 && target[1] > 0) wv.scrollTo(target[0], target[1])
            }, delay)
        }
    }

    private fun armTimeout(gen: Int) {
        handler.postDelayed({
            if (gen == generation && refreshing) {
                reloadInFlight = false
                finishCycle(gen, success = false)
            }
        }, Config.REFRESH_TIMEOUT_MS + 3_000)
    }

    private fun finishCycle(gen: Int, success: Boolean) {
        if (gen != generation) return
        if (success) lastSyncMs = System.currentTimeMillis()
        refreshing = false
        host.onRefreshStateChanged()
        if (success) captureTimestamp(null)
    }

    private fun setRefreshing(v: Boolean) {
        refreshing = v
        host.onRefreshStateChanged()
    }

    private fun captureTimestamp(done: (() -> Unit)?) {
        val wv = host.webView
        if (wv == null) {
            done?.invoke()
            return
        }
        wv.evaluateJavascript(PageScripts.timestamps()) { raw ->
            dataTimestamp = TimestampParser.newest(PageScripts.parseStringList(raw), System.currentTimeMillis())
            host.onRefreshStateChanged()
            done?.invoke()
        }
    }

    /** Short description of what the auto refresh is doing, shown in the status line. */
    fun autoLabel(): String {
        val label = Config.formatIntervalLabel(intervalSeconds)
        return when {
            !autoRefreshEnabled -> "Auto off"
            !isSessionEligible() -> "Market closed"
            !host.canAutoRefresh() -> "Auto paused"
            mode == Mode.FALLBACK -> "Auto paused"
            else -> "Auto $label"
        }
    }
}
