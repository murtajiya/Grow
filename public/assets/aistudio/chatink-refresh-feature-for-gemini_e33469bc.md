# Task for the AI assistant: add the "market-hours auto refresh + data status" feature to my existing Android app

My app already has a `WebView` showing https://chartink.com/dashboard/488230. Add the feature below by copying the
files in this document into my project (Kotlin, `minSdk 26`, no extra libraries, only `android.*`, `java.time`, `org.json`).
Keep my existing code and UI; only integrate. Change the `package chartink.app` line to my app's package and keep
`R.raw.market_calendar` / `R.drawable` references valid.

## What the feature does
- Every 30 s, only while: app is in the foreground, NSE is open (Mon-Fri 09:15-15:30 IST minus holidays), device is online,
  a `chartink.com/dashboard...` page is showing and loaded, no popup/error overlay, no cycle already running.
- **Partial refresh first:** `PageScripts` clicks the dashboard's own visible widget refresh buttons (no page reload).
  If none exist, it reloads the dashboard and restores scroll (automatic reloads stop after the user taps the page; the
  manual button still works).
- Parses a visible "last updated" timestamp from the page; status = CONNECTED / REFRESHING / OFFLINE / DATA DELAYED (only when
  market open and the page's own timestamp is >15 min old).

## Integration steps (do these in my existing Activity)
1. Copy `Config.kt, UrlPolicy.kt, MarketCalendar.kt, TimestampParser.kt, PageScripts.kt, RefreshController.kt, NetworkMonitor.kt`
   into my package. Copy `market_calendar.txt` to `res/raw/` (update its HOLIDAY lines yearly).
2. In my Activity create:
   `calendar = MarketCalendar.parse(resources.openRawResource(R.raw.market_calendar).bufferedReader().use { it.readText() })`
   `controller = RefreshController(calendar, host)` where my Activity implements `RefreshController.Host`
   (`webView`, `isOnline()`, `canAutoRefresh()`, `onRefreshStateChanged()`), and
   `network = NetworkMonitor(this) { online -> webView.setNetworkAvailable(online); updateStatus() }`.
3. Call the hooks:
   - `onStart`: `network.start()`; `onStop`: `network.stop()`
   - `onResume`: `controller.onForeground()`; `onPause`: `controller.onBackground()`
   - `WebViewClient.onPageFinished` (when no load error): `controller.onPageLoaded()`
   - `WebViewClient.onReceivedError` (main frame): `controller.onLoadFailed()`
   - WebView touch listener, on a tap (not a scroll): `controller.markInteracted()`
   - Refresh button: `controller.refreshNow()`
   - Never refresh while offline (`canAutoRefresh()` + `isOnline()` already guard this).
4. Show status from `controller.refreshing`, `controller.isDataDelayed()`, `controller.dataTimestamp`
   (`TimestampParser.label(...)`), `controller.lastSyncMs`, `controller.autoLabel()`, and `network.online`. Do not label website
   connectivity as "live market data".
5. Requirements: `INTERNET` + `ACCESS_NETWORK_STATE` permissions; WebView `javaScriptEnabled = true`.
   Do not add a JavaScript interface, do not disable SSL validation, do not inject scripts other than those in `PageScripts`.
6. `MainActivity.kt` below is a complete working reference for how the pieces are wired; reuse only what my app lacks.


---
### `Config.kt`
```kotlin
package chartink.app

/** App-wide constants. The dashboard URL is fixed by requirement and must not change. */
object Config {
    const val HOME_URL = "https://chartink.com/dashboard/488230"

    /** Auto refresh cadence while the NSE session is open. */
    const val REFRESH_INTERVAL_MS = 30_000L

    /** Hard stop for a single refresh cycle so a stuck request can never block the next one. */
    const val REFRESH_TIMEOUT_MS = 20_000L

    /**
     * "DATA DELAYED" is shown only when the page itself shows a timestamp that is older than this
     * while the market is open. Intraday scans run on candles, so some lag is normal.
     */
    const val DELAYED_AFTER_MS = 15 * 60_000L
}
```

---
### `UrlPolicy.kt`
```kotlin
package chartink.app

import android.net.Uri
import java.util.Locale

/** Decides which navigations stay inside the app. Pure string logic apart from Uri parsing. */
object UrlPolicy {
    private val CHARTINK_HOSTS = listOf("chartink.com")

    /** Hosts (and their sub-domains) other than Chartink that may load inside the app (payment checkout). */
    private val EXTRA_IN_APP_HOSTS = listOf("razorpay.com")

    private fun hostMatches(host: String?, roots: List<String>): Boolean {
        val h = host?.lowercase(Locale.ROOT) ?: return false
        return roots.any { h == it || h.endsWith(".$it") }
    }

    fun isChartink(uri: Uri): Boolean = hostMatches(uri.host, CHARTINK_HOSTS)

    fun isInApp(uri: Uri): Boolean =
        isChartink(uri) || hostMatches(uri.host, EXTRA_IN_APP_HOSTS)

    /** Pages where the 30 s auto refresh may run: Chartink dashboards only. */
    fun isDashboard(url: String?): Boolean {
        if (url.isNullOrEmpty()) return false
        val uri = Uri.parse(url)
        if (uri.scheme != "https" || !isChartink(uri)) return false
        val path = uri.path ?: return false
        return path == "/dashboard" || path.startsWith("/dashboard/")
    }

    /** http -> https for Chartink links (cleartext traffic is disabled for the app). */
    fun upgradeToHttps(uri: Uri): Uri =
        if (uri.scheme == "http") uri.buildUpon().scheme("https").build() else uri
}
```

---
### `MarketCalendar.kt`
```kotlin
package chartink.app

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * NSE equity session schedule in IST: Mon-Fri 09:15-15:30, minus listed holidays, plus optional
 * special sessions that replace a given day's schedule. Data comes from res/raw/market_calendar.txt.
 */
class MarketCalendar(
    private val holidays: Set<LocalDate>,
    private val specials: Map<LocalDate, Session>,
) {
    data class Session(val start: LocalTime, val end: LocalTime)

    fun isOpen(now: ZonedDateTime = ZonedDateTime.now(IST)): Boolean {
        val local = now.withZoneSameInstant(IST)
        val date = local.toLocalDate()
        val time = local.toLocalTime()
        specials[date]?.let { return time >= it.start && time < it.end }
        if (date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY) return false
        if (date in holidays) return false
        return time >= REGULAR_OPEN && time < REGULAR_CLOSE
    }

    fun isOpenAt(epochMs: Long): Boolean =
        isOpen(java.time.Instant.ofEpochMilli(epochMs).atZone(IST))

    companion object {
        val IST: ZoneId = ZoneId.of("Asia/Kolkata")
        val REGULAR_OPEN: LocalTime = LocalTime.of(9, 15)
        val REGULAR_CLOSE: LocalTime = LocalTime.of(15, 30)

        /** Parses the text format documented at the top of market_calendar.txt. Bad lines are skipped. */
        fun parse(text: String): MarketCalendar {
            val holidays = HashSet<LocalDate>()
            val specials = HashMap<LocalDate, Session>()
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val parts = line.split(Regex("\\s+"))
                try {
                    when (parts[0].uppercase()) {
                        "HOLIDAY" -> holidays += LocalDate.parse(parts[1])
                        "SPECIAL" -> specials[LocalDate.parse(parts[1])] =
                            Session(LocalTime.parse(parts[2]), LocalTime.parse(parts[3]))
                    }
                } catch (_: Exception) {
                    // ignore malformed line
                }
            }
            return MarketCalendar(holidays, specials)
        }
    }
}
```

---
### `TimestampParser.kt`
```kotlin
package chartink.app

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Turns timestamp-looking text found on a Chartink page (e.g. "Last updated: 14:31:05") into an
 * instant. Times without a zone are read as IST, because Chartink is an Indian-market site.
 * This is a best-effort reader of what the page displays; it never invents a timestamp.
 */
object TimestampParser {
    private val IST: ZoneId = ZoneId.of("Asia/Kolkata")

    data class Parsed(val epochMs: Long, val raw: String, val hasSeconds: Boolean)

    private val TIME = Regex("""(?<![\d:])(\d{1,2}):(\d{2})(?::(\d{2}))?(?!\d)(?:\s*([AaPp])\.?[Mm]\.?)?""")
    private val D_DMY = Regex("""(?<!\d)(\d{1,2})[-/.](\d{1,2})[-/.](\d{4})(?!\d)""")
    private val D_YMD = Regex("""(?<!\d)(\d{4})-(\d{1,2})-(\d{1,2})(?!\d)""")
    private val D_D_MON_Y = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th)?[\s-]+([A-Za-z]{3,9})\.?,?[\s-]+(\d{4})""")
    private val D_MON_D_Y = Regex("""([A-Za-z]{3,9})\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})""")
    private val D_D_MON = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th)?[\s-]+([A-Za-z]{3,9})\b""")
    private val D_MON_D = Regex("""\b([A-Za-z]{3,9})\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?!\d)""")

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private fun month(name: String): Int? {
        val i = MONTHS.indexOf(name.take(3).lowercase(Locale.ROOT))
        return if (i >= 0) i + 1 else null
    }

    private fun findDate(text: String, today: LocalDate): LocalDate? {
        try {
            D_YMD.find(text)?.let { return LocalDate.of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }
            D_DMY.find(text)?.let { return LocalDate.of(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
            D_D_MON_Y.find(text)?.let { m ->
                month(m.groupValues[2])?.let { return LocalDate.of(m.groupValues[3].toInt(), it, m.groupValues[1].toInt()) }
            }
            D_MON_D_Y.find(text)?.let { m ->
                month(m.groupValues[1])?.let { return LocalDate.of(m.groupValues[3].toInt(), it, m.groupValues[2].toInt()) }
            }
            val noYear: LocalDate? =
                D_D_MON.find(text)?.let { m -> month(m.groupValues[2])?.let { LocalDate.of(today.year, it, m.groupValues[1].toInt()) } }
                    ?: D_MON_D.find(text)?.let { m -> month(m.groupValues[1])?.let { LocalDate.of(today.year, it, m.groupValues[2].toInt()) } }
            if (noYear != null) return if (noYear.isAfter(today.plusDays(1))) noYear.minusYears(1) else noYear
        } catch (_: Exception) {
            // invalid calendar date such as 31 Feb
        }
        return null
    }

    private fun parseIso(text: String): Long? {
        val t = text.trim()
        if (!Regex("""^\d{4}-\d{2}-\d{2}T""").containsMatchIn(t)) return null
        return try { OffsetDateTime.parse(t, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli() } catch (_: Exception) {
            try { Instant.parse(t).toEpochMilli() } catch (_: Exception) {
                try { LocalDateTime.parse(t).atZone(IST).toInstant().toEpochMilli() } catch (_: Exception) { null }
            }
        }
    }

    /** Returns the epoch millis for one candidate string, or null when no usable time is in it. */
    fun parseOne(text: String, nowMs: Long): Pair<Long, Boolean>? {
        parseIso(text)?.let { return it to true }
        val now = Instant.ofEpochMilli(nowMs).atZone(IST)
        val tm = TIME.find(text) ?: return null
        var h = tm.groupValues[1].toInt()
        val mi = tm.groupValues[2].toInt()
        val hasSeconds = tm.groupValues[3].isNotEmpty()
        val s = if (hasSeconds) tm.groupValues[3].toInt() else 0
        val ap = tm.groupValues[4]
        if (ap.isNotEmpty()) {
            if (h !in 1..12) return null
            h = h % 12 + if (ap.equals("p", ignoreCase = true)) 12 else 0
        }
        if (h > 23 || mi > 59 || s > 59) return null
        val rest = text.removeRange(tm.range)
        val date = findDate(rest, now.toLocalDate())
        var ts: ZonedDateTime = (date ?: now.toLocalDate()).atTime(h, mi, s).atZone(IST)
        if (date == null && ts.isAfter(now.plusMinutes(5))) ts = ts.minusDays(1) // "15:30" read at 09:00 next day
        if (ts.isAfter(now.plusMinutes(10))) return null // future timestamps are not credible
        return ts.toInstant().toEpochMilli() to hasSeconds
    }

    /** Newest usable timestamp among the strings found on the page. */
    fun newest(candidates: List<String>, nowMs: Long): Parsed? {
        var best: Parsed? = null
        for (c in candidates) {
            val (ms, sec) = parseOne(c, nowMs) ?: continue
            if (best == null || ms > best.epochMs) best = Parsed(ms, c.trim().take(80), sec)
        }
        return best
    }

    /** Short label such as "14:31:05" or "20 Nov 15:30" (date shown when not today). */
    fun label(p: Parsed, nowMs: Long): String {
        val ts = Instant.ofEpochMilli(p.epochMs).atZone(IST)
        val today = Instant.ofEpochMilli(nowMs).atZone(IST).toLocalDate()
        val time = ts.format(DateTimeFormatter.ofPattern(if (p.hasSeconds) "HH:mm:ss" else "HH:mm"))
        return if (ts.toLocalDate() == today) time
        else ts.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)) + " " + time
    }
}
```

---
### `PageScripts.kt`
```kotlin
package chartink.app

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Small, self-contained snippets run with evaluateJavascript(). None of them touch cookies, storage,
 * forms, network APIs or authentication; they only (a) click Chartink's OWN visible widget refresh
 * buttons so the site refreshes its data itself, and (b) read visible text to find a timestamp.
 * No JavaScript interface is exposed to the page.
 */
object PageScripts {

    /** Same source as tools/test/refresh_js_test.js, which exercises it against sample DOMs. */
    private const val REFRESH_TEMPLATE = """
(function (FORCE) {
  try {
    var S = window.__ctkRefresh = { done: false, clicked: 0, attempted: 0, started: Date.now(), lastActivity: Date.now(), clickedAt: 0 };
    function finish() { S.done = true; try { if (S.mo) S.mo.disconnect(); } catch (e) {} try { if (S.po) S.po.disconnect(); } catch (e) {} }

    var ae = document.activeElement;
    if (!FORCE && ae && ae !== document.body && ae !== document.documentElement) {
      var tg = (ae.tagName || '').toLowerCase();
      if (tg === 'input' || tg === 'textarea' || tg === 'select' || ae.isContentEditable) {
        finish(); return JSON.stringify({ status: 'BUSY', why: 'input-focus' });
      }
    }
    if (document.querySelector('.modal.show, .modal.in, [aria-modal="true"], .swal2-shown, .swal-overlay--show-modal')) {
      finish(); return JSON.stringify({ status: 'BUSY', why: 'dialog-open' });
    }

    var INC = /refresh|reload|fa-sync|fa-redo|fa-rotate-(left|right)|arrow-clockwise|arrow-repeat|arrow-counterclockwise|\bsync\b|autorenew/i;
    var EXC = /auto[-_ ]?refresh|refresh[-_ ]?(interval|rate|every|setting|option|toggle|switch)|refreshing|\bspin|loading|disabled|toggle|switch|dropdown|setting|checkbox|interval/i;
    var BAD_ANCESTOR = 'nav, footer, .navbar, [role="navigation"], .modal, .dropdown-menu, [role="menu"]';

    function cls(el) { var c = el.className; if (c && typeof c !== 'string') c = c.baseVal || ''; return c || ''; }
    function sig(el) {
      var s = [el.getAttribute('title'), el.getAttribute('aria-label'), el.getAttribute('data-original-title'),
               el.getAttribute('data-bs-original-title'), el.getAttribute('data-tooltip'), el.getAttribute('data-title'),
               el.id, el.getAttribute('name'), cls(el)].join(' ');
      var t = (el.tagName || '').toLowerCase();
      if (t === 'button' || t === 'a') { var tx = (el.textContent || '').trim(); if (tx.length <= 20) s += ' ' + tx; }
      return s;
    }
    function ok(el) {
      if (!el || el.disabled || el.getAttribute('aria-disabled') === 'true') return false;
      var t = (el.tagName || '').toLowerCase();
      if (t === 'input' || t === 'select' || t === 'textarea') return false;
      if (t === 'button' && (el.getAttribute('type') || '').toLowerCase() === 'submit') return false;
      if (t === 'a') { var h = el.getAttribute('href'); if (h && h !== '#' && h.indexOf('javascript:') !== 0) return false; }
      if (el.closest && el.closest(BAD_ANCESTOR)) return false;
      if (EXC.test(sig(el))) return false;
      var r = el.getClientRects(); if (!r || r.length === 0) return false;
      var cs = window.getComputedStyle(el);
      if (cs.visibility === 'hidden' || cs.display === 'none' || cs.pointerEvents === 'none') return false;
      return true;
    }

    var nodes = document.querySelectorAll('button, a, [role="button"], [onclick], i, span, svg, img, [title], [aria-label], [data-original-title]');
    var targets = [];
    for (var i = 0; i < nodes.length && i < 20000; i++) {
      var el = nodes[i], s = sig(el);
      if (!INC.test(s) || EXC.test(s)) continue;
      var tgt = el, t = (el.tagName || '').toLowerCase();
      if (t === 'i' || t === 'span' || t === 'svg' || t === 'img' || t === 'path') {
        var c = el.closest && el.closest('button, a, [role="button"], [onclick]'); if (c) tgt = c;
      }
      if (targets.indexOf(tgt) >= 0 || !ok(tgt)) continue;
      targets.push(tgt);
    }
    if (targets.length === 0) { finish(); return JSON.stringify({ status: 'NONE', why: 'no-refresh-controls' }); }
    if (targets.length > 40) { finish(); return JSON.stringify({ status: 'NONE', why: 'too-many-candidates' }); }

    try { S.mo = new MutationObserver(function () { S.lastActivity = Date.now(); });
          S.mo.observe(document.body, { childList: true, subtree: true, characterData: true }); } catch (e) {}
    try { S.po = new PerformanceObserver(function (l) {
            var es = l.getEntries();
            for (var k = 0; k < es.length; k++) { var it = es[k].initiatorType; if (it === 'xmlhttprequest' || it === 'fetch') S.lastActivity = Date.now(); }
          }); S.po.observe({ entryTypes: ['resource'] }); } catch (e) {}

    targets.forEach(function (el, idx) {
      setTimeout(function () {
        S.attempted++;
        try { el.click(); S.clicked++; S.clickedAt = Date.now(); S.lastActivity = Date.now(); } catch (e) {}
      }, idx * 120);
    });
    var iv = setInterval(function () {
      var now = Date.now();
      var allAttempted = S.attempted >= targets.length;
      if (now - S.started > 8000 || (allAttempted && now - S.lastActivity > 1000)) { clearInterval(iv); finish(); }
    }, 250);
    return JSON.stringify({ status: 'CLICKED', n: targets.length });
  } catch (e) {
    try { window.__ctkRefresh.done = true; } catch (e2) {}
    return JSON.stringify({ status: 'ERROR', why: String(e) });
  }
})(__FORCE__)
"""

    private const val POLL = """
(function () { var s = window.__ctkRefresh; return JSON.stringify({ done: !s || s.done === true, clicked: s ? s.clicked : 0 }); })()
"""

    private const val TIMESTAMPS = """
(function () {
  try {
    var out = [], n = 0;
    var times = document.querySelectorAll('time[datetime]');
    for (var i = 0; i < times.length && n < 20; i++) { out.push(times[i].getAttribute('datetime')); n++; }
    var txt = (document.body && (document.body.innerText || document.body.textContent)) || '';
    if (txt.length > 400000) txt = txt.slice(0, 400000);
    var lines = txt.split(/\n+/);
    var re = /(last\s*(?:updated|refreshed|update)|updated|as\s*(?:of|on)|refreshed|data\s*(?:as|time)|timestamp)/i;
    for (var j = 0; j < lines.length && n < 40; j++) {
      var L = lines[j];
      if (L.length <= 160 && re.test(L) && /\d{1,2}:\d{2}/.test(L)) { out.push(L.trim()); n++; }
    }
    return JSON.stringify(out);
  } catch (e) { return '[]'; }
})()
"""

    fun refreshStart(force: Boolean): String = REFRESH_TEMPLATE.replace("__FORCE__", if (force) "true" else "false")
    fun poll(): String = POLL
    fun timestamps(): String = TIMESTAMPS

    /** evaluateJavascript hands back a JSON-encoded string (or "null"); undo that one layer. */
    private fun unwrap(raw: String?): String? {
        if (raw == null || raw == "null") return null
        return try { JSONTokener(raw).nextValue() as? String } catch (_: Exception) { null }
    }

    fun parseObject(raw: String?): JSONObject? =
        try { unwrap(raw)?.let { JSONObject(it) } } catch (_: Exception) { null }

    fun parseStringList(raw: String?): List<String> = try {
        val arr = JSONArray(unwrap(raw) ?: "[]")
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    } catch (_: Exception) { emptyList() }
}
```

---
### `RefreshController.kt`
```kotlin
package chartink.app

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

    private val tick = object : Runnable {
        override fun run() {
            if (!foreground) return
            autoTick()
            handler.postDelayed(this, Config.REFRESH_INTERVAL_MS)
        }
    }

    // ---- lifecycle ---------------------------------------------------------------------------

    fun onForeground() {
        foreground = true
        handler.removeCallbacks(tick)
        val sinceSync = if (lastSyncMs == 0L) 0L else System.currentTimeMillis() - lastSyncMs
        handler.postDelayed(tick, (Config.REFRESH_INTERVAL_MS - sinceSync).coerceIn(1_000L, Config.REFRESH_INTERVAL_MS))
    }

    /** Stops all timers and abandons any in-flight cycle (nothing runs while backgrounded). */
    fun onBackground() {
        foreground = false
        generation++
        handler.removeCallbacksAndMessages(null)
        reloadInFlight = false
        if (refreshing) { refreshing = false; host.onRefreshStateChanged() }
    }

    fun markInteracted() { userInteracted = true }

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
        handler.postDelayed({ if (gen == generation) captureTimestamp(null) }, 2_500)
        handler.postDelayed({ if (gen == generation) captureTimestamp(null) }, 8_000)
        host.onRefreshStateChanged()
    }

    // ---- refresh -----------------------------------------------------------------------------

    fun refreshNow() = refresh(manual = true)

    private fun autoTick() {
        if (refreshing) return
        if (!calendar.isOpen()) return
        if (!host.isOnline()) return
        if (!host.canAutoRefresh()) return
        // Skip if something (page load, manual refresh) already synced within the last 20 s: avoids back-to-back requests.
        if (System.currentTimeMillis() - lastSyncMs < Config.REFRESH_INTERVAL_MS * 2 / 3) return
        refresh(manual = false)
    }

    private fun refresh(manual: Boolean) {
        val wv = host.webView ?: return
        if (refreshing) return                       // never overlap requests
        if (!host.isOnline()) { host.onRefreshStateChanged(); return }

        val gen = ++generation
        if (!UrlPolicy.isDashboard(wv.url)) {
            if (manual) startReload(wv, gen)         // other pages: a plain reload on explicit request
            return
        }
        setRefreshing(true)
        armTimeout(gen)
        wv.evaluateJavascript(PageScripts.refreshStart(force = manual)) { raw ->
            if (gen != generation) return@evaluateJavascript
            when (PageScripts.parseObject(raw)?.optString("status")) {
                "CLICKED" -> { mode = Mode.PARTIAL; poll(gen, System.currentTimeMillis()) }
                "NONE" -> {
                    mode = Mode.FALLBACK
                    if (manual || !userInteracted) startReload(wv, gen) else finishCycle(gen, success = false)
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
        }, 400)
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
            if (gen == generation && refreshing) { reloadInFlight = false; finishCycle(gen, success = false) }
        }, Config.REFRESH_TIMEOUT_MS + 5_000)
    }

    private fun finishCycle(gen: Int, success: Boolean) {
        if (gen != generation) return
        if (success) lastSyncMs = System.currentTimeMillis()
        refreshing = false
        host.onRefreshStateChanged()
        if (success) captureTimestamp(null)
    }

    private fun setRefreshing(v: Boolean) { refreshing = v; host.onRefreshStateChanged() }

    private fun captureTimestamp(done: (() -> Unit)?) {
        val wv = host.webView
        if (wv == null) { done?.invoke(); return }
        wv.evaluateJavascript(PageScripts.timestamps()) { raw ->
            dataTimestamp = TimestampParser.newest(PageScripts.parseStringList(raw), System.currentTimeMillis())
            host.onRefreshStateChanged()
            done?.invoke()
        }
    }

    /** Short description of what the auto refresh is doing, shown in the status line. */
    fun autoLabel(): String = when {
        !calendar.isOpen() -> "Market closed"
        !host.canAutoRefresh() -> "Auto paused"
        mode == Mode.FALLBACK && userInteracted -> "Auto paused"
        mode == Mode.FALLBACK -> "Auto 30s (reload)"
        else -> "Auto 30s"
    }
}
```

---
### `NetworkMonitor.kt`
```kotlin
package chartink.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper

/** Reports whether the device has an internet-capable default network. Callbacks arrive on the main thread. */
class NetworkMonitor(context: Context, private val onChange: (Boolean) -> Unit) {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var registered = false

    var online: Boolean = currentlyOnline()
        private set

    private fun currentlyOnline(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun update(value: Boolean) {
        if (value != online) { online = value; onChange(value) }
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
            update(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        override fun onLost(network: Network) = update(false)
    }

    fun start() {
        if (registered) return
        online = currentlyOnline()
        cm.registerDefaultNetworkCallback(callback, handler)
        registered = true
    }

    fun stop() {
        if (!registered) return
        try { cm.unregisterNetworkCallback(callback) } catch (_: IllegalArgumentException) {}
        registered = false
    }
}
```

---
### `MainActivity.kt`
```kotlin
package chartink.app

import android.animation.ObjectAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

/**
 * Single-activity WebView wrapper for https://chartink.com/dashboard/488230.
 * All data, login, screeners and charts are the original Chartink website; the app only adds
 * native chrome, session persistence, connectivity/status handling and the refresh controller.
 */
class MainActivity : Activity(), RefreshController.Host {

    private enum class Conn(val label: String, val color: Int) {
        CONNECTED("CONNECTED", 0xFF16A34A.toInt()),
        REFRESHING("REFRESHING", 0xFF2563EB.toInt()),
        OFFLINE("OFFLINE", 0xFFDC2626.toInt()),
        UNREACHABLE("UNREACHABLE", 0xFFDC2626.toInt()),
        DELAYED("DATA DELAYED", 0xFFD97706.toInt()),
    }

    // ---- views / state -----------------------------------------------------------------------
    private lateinit var toolbar: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var backBtn: ImageButton
    private lateinit var refreshBtn: ImageButton
    private lateinit var progress: ProgressBar
    private lateinit var container: FrameLayout
    private lateinit var errorOverlay: LinearLayout
    private lateinit var errorDetail: TextView
    private lateinit var bottomBar: LinearLayout
    private val navItems = ArrayList<LinearLayout>()
    private val navLabels = ArrayList<TextView>()
    private var navBack: LinearLayout? = null
    private var navForward: LinearLayout? = null
    private var spinner: ObjectAnimator? = null

    override var webView: WebView? = null
    private val popups = ArrayList<Pair<Dialog, WebView>>()

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var calendar: MarketCalendar
    private lateinit var controller: RefreshController
    private lateinit var network: NetworkMonitor
    private val handler = Handler(Looper.getMainLooper())

    private var pageLoading = false
    private var loadError: String? = null       // non-null while the error overlay is showing
    private var failedUrl: String? = null
    private var resumed = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingDownload: Array<String?>? = null
    private var downX = 0f
    private var downY = 0f

    private val statusTick = object : Runnable {
        override fun run() { updateStatus(); handler.postDelayed(this, 10_000) }
    }

    // ---- lifecycle ---------------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("chatink", MODE_PRIVATE)
        calendar = MarketCalendar.parse(resources.openRawResource(R.raw.market_calendar).bufferedReader().use { it.readText() })
        controller = RefreshController(calendar, this)
        network = NetworkMonitor(this) { online -> onNetworkChanged(online) }

        buildUi()
        webView = createWebView(popup = false).also { container.addView(it, 0) }

        val restored = savedInstanceState?.let { webView!!.restoreState(it) } != null
        if (!restored) webView!!.loadUrl(prefs.getString(KEY_LAST_DASHBOARD, null) ?: Config.HOME_URL)
        updateNav(); updateStatus()
    }

    override fun onStart() {
        super.onStart()
        network.start()
        webView?.setNetworkAvailable(network.online)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        webView?.onResume()
        webView?.resumeTimers()
        controller.onForeground()
        handler.post(statusTick)
        updateStatus()
    }

    override fun onPause() {
        resumed = false
        controller.onBackground()                 // nothing refreshes while backgrounded
        handler.removeCallbacks(statusTick)
        webView?.onPause()
        webView?.pauseTimers()
        CookieManager.getInstance().flush()       // persist the login session
        super.onPause()
    }

    override fun onStop() {
        network.stop()
        CookieManager.getInstance().flush()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView?.saveState(outState)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        controller.onBackground()
        network.stop()
        spinner?.cancel()
        popups.toList().forEach { (d, _) -> d.dismiss() }
        fileCallback?.onReceiveValue(null); fileCallback = null
        webView?.let { container.removeView(it); it.destroy() }
        webView = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)   // manifest handles rotation: the page is NOT reloaded
        applyBarSizes()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else super.onBackPressed()
    }

    // ---- RefreshController.Host --------------------------------------------------------------

    override fun isOnline(): Boolean = network.online

    override fun canAutoRefresh(): Boolean =
        resumed && loadError == null && !pageLoading && popups.isEmpty() &&
            webView?.visibility == View.VISIBLE && UrlPolicy.isDashboard(webView?.url)

    override fun onRefreshStateChanged() = updateStatus()

    private fun onNetworkChanged(online: Boolean) {
        webView?.setNetworkAvailable(online)
        if (online && loadError != null) retry()  // recover the page that failed while offline
        updateStatus()
    }

    // ---- UI ----------------------------------------------------------------------------------

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun ripple(): Int {
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        return tv.resourceId
    }

    private fun tint() = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(0xFF1F2937.toInt(), 0xFFB0B7C3.toInt()),
    )

    private fun iconButton(res: Int, desc: String, onClick: () -> Unit) = ImageButton(this).apply {
        setImageResource(res)
        imageTintList = tint()
        setBackgroundResource(ripple())
        contentDescription = desc
        scaleType = ImageView.ScaleType.CENTER
        setOnClickListener { onClick() }
    }

    private fun navItem(res: Int, label: String, onClick: () -> Unit): LinearLayout {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = label
            setBackgroundResource(ripple())
            setOnClickListener { onClick() }
        }
        val icon = ImageView(this).apply { setImageResource(res); imageTintList = tint() }
        val text = TextView(this).apply {
            this.text = label; textSize = 10f; setTextColor(0xFF4B5563.toInt()); gravity = Gravity.CENTER
        }
        item.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
        item.addView(text)
        navItems += item; navLabels += text
        return item
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }

        toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.WHITE); setPadding(dp(2), 0, dp(2), 0)
        }
        backBtn = iconButton(R.drawable.ic_back, "Back") { webView?.takeIf { it.canGoBack() }?.goBack() }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), 0, dp(4), 0) }
        titles.addView(TextView(this).apply {
            text = getString(R.string.app_name); textSize = 16f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF111827.toInt()); maxLines = 1
        })
        statusView = TextView(this).apply {
            textSize = 11f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setTextColor(0xFF6B7280.toInt())
        }
        titles.addView(statusView)
        refreshBtn = iconButton(R.drawable.ic_refresh, "Refresh") { manualRefresh() }
        toolbar.addView(backBtn, LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT))
        toolbar.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        toolbar.addView(refreshBtn, LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.toolbar_height)))
        root.addView(View(this).apply { setBackgroundColor(0xFFE5E7EB.toInt()) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))

        container = FrameLayout(this)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
            progressTintList = ColorStateList.valueOf(0xFF2563EB.toInt())
        }
        container.addView(progress, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.TOP))

        errorOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.WHITE)
            setPadding(dp(32), dp(32), dp(32), dp(32)); visibility = View.GONE; isClickable = true
        }
        errorOverlay.addView(TextView(this).apply {
            text = "Can't load Chartink"; textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF111827.toInt()); gravity = Gravity.CENTER
        })
        errorDetail = TextView(this).apply {
            textSize = 14f; setTextColor(0xFF4B5563.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(16))
        }
        errorOverlay.addView(errorDetail)
        errorOverlay.addView(Button(this).apply { text = "Retry"; setOnClickListener { retry() } })
        container.addView(errorOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(View(this).apply { setBackgroundColor(0xFFE5E7EB.toInt()) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        bottomBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Color.WHITE) }
        navBack = navItem(R.drawable.ic_back, "Back") { webView?.takeIf { it.canGoBack() }?.goBack() }
        navForward = navItem(R.drawable.ic_forward, "Forward") { webView?.takeIf { it.canGoForward() }?.goForward() }
        val navHome = navItem(R.drawable.ic_home, "Home") { goHome() }
        val navRefresh = navItem(R.drawable.ic_refresh, "Refresh") { manualRefresh() }
        for (n in listOf(navBack!!, navForward!!, navHome, navRefresh)) {
            bottomBar.addView(n, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        root.addView(bottomBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.bottom_bar_height)))

        setContentView(root)
        applyBarSizes()
    }

    /** Compact bars in landscape (values-land overrides the dimens); labels hidden there. */
    private fun applyBarSizes() {
        toolbar.layoutParams.height = resources.getDimensionPixelSize(R.dimen.toolbar_height)
        bottomBar.layoutParams.height = resources.getDimensionPixelSize(R.dimen.bottom_bar_height)
        val labels = resources.getBoolean(R.bool.show_nav_labels)
        navLabels.forEach { it.visibility = if (labels) View.VISIBLE else View.GONE }
        toolbar.requestLayout(); bottomBar.requestLayout()
    }

    private fun updateNav() {
        val wv = webView
        val canBack = wv?.canGoBack() == true
        val canFwd = wv?.canGoForward() == true
        backBtn.isEnabled = canBack
        navBack?.isEnabled = canBack; navBack?.alpha = if (canBack) 1f else 0.4f
        navForward?.isEnabled = canFwd; navForward?.alpha = if (canFwd) 1f else 0.4f
    }

    private fun connState(): Conn = when {
        !network.online -> Conn.OFFLINE
        loadError != null -> Conn.UNREACHABLE
        controller.refreshing -> Conn.REFRESHING
        controller.isDataDelayed() -> Conn.DELAYED
        else -> Conn.CONNECTED
    }

    private fun updateStatus() {
        val state = connState()
        val now = System.currentTimeMillis()
        val ts = controller.dataTimestamp
        // Prefer the timestamp the page itself shows; otherwise say plainly that this is the app's own sync time.
        val updated = when {
            ts != null -> "Data " + TimestampParser.label(ts, now)
            controller.lastSyncMs > 0 -> "Synced " + DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(controller.lastSyncMs))
            else -> null
        }
        val sb = SpannableStringBuilder()
        val head = "● ${state.label}"
        sb.append(head)
        sb.setSpan(ForegroundColorSpan(state.color), 0, head.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        listOfNotNull(updated, controller.autoLabel()).forEach { sb.append("  ·  ").append(it) }
        statusView.text = sb

        val spinning = state == Conn.REFRESHING
        if (spinning && spinner == null) {
            spinner = ObjectAnimator.ofFloat(refreshBtn, View.ROTATION, 0f, 360f).apply {
                duration = 900; repeatCount = ObjectAnimator.INFINITE; interpolator = LinearInterpolator(); start()
            }
        } else if (!spinning && spinner != null) {
            spinner?.cancel(); spinner = null; refreshBtn.rotation = 0f
        }
    }

    // ---- actions -----------------------------------------------------------------------------

    private fun manualRefresh() {
        if (loadError != null) retry() else controller.refreshNow()
    }

    private fun goHome() {
        loadError?.let { hideError() }
        webView?.loadUrl(Config.HOME_URL)
    }

    private fun retry() {
        val wv = webView ?: return
        hideError()
        val target = failedUrl
        if (target != null) wv.loadUrl(target) else wv.reload()
    }

    private fun showError(message: String, url: String?) {
        loadError = message; failedUrl = url ?: failedUrl
        errorDetail.text = message
        errorOverlay.visibility = View.VISIBLE
        progress.visibility = View.GONE
        controller.onLoadFailed()
        updateStatus()
    }

    private fun hideError() {
        loadError = null
        errorOverlay.visibility = View.GONE
        updateStatus()
    }

    private fun openExternal(uri: Uri) {
        try { startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)) }
        catch (_: ActivityNotFoundException) { Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show() }
    }

    /** true = handled here (do not load in the WebView). */
    private fun handleNavigation(uri: Uri): Boolean {
        return when (uri.scheme?.lowercase()) {
            "http", "https" -> when {
                !UrlPolicy.isInApp(uri) -> { openExternal(uri); true }
                uri.scheme == "http" -> { webView?.loadUrl(UrlPolicy.upgradeToHttps(uri).toString()); true }
                else -> false
            }
            "about", "blob", "data", "javascript" -> false
            "tel", "mailto", "sms", "geo" -> { openExternal(uri); true }
            else -> true // file:, content:, intent:, custom schemes are blocked
        }
    }

    // ---- WebView -----------------------------------------------------------------------------

    private fun createWebView(popup: Boolean): WebView {
        val wv = WebView(this)
        wv.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        wv.setBackgroundColor(Color.WHITE)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = false     // only user-gesture popups
            setSupportMultipleWindows(true)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            safeBrowsingEnabled = true
            // Fit wide tables/charts to the screen instead of scrolling sideways; pinch zoom stays available.
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(wv, true) }
        wv.setDownloadListener { url, ua, cd, mime, _ -> startDownload(url, ua, cd, mime) }
        if (popup) {
            wv.webViewClient = PopupClient()
        } else {
            wv.webViewClient = MainClient()
            wv.webChromeClient = MainChrome()
            val slop = ViewConfiguration.get(this).scaledTouchSlop
            wv.setOnTouchListener { _, ev ->                    // a tap (not a scroll) means the user changed page state
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y }
                    MotionEvent.ACTION_UP -> if (abs(ev.x - downX) < slop && abs(ev.y - downY) < slop) controller.markInteracted()
                }
                false
            }
        }
        if (popup) wv.webChromeClient = PopupChrome()
        return wv
    }

    private fun saveLastDashboard(url: String?) {
        if (UrlPolicy.isDashboard(url)) prefs.edit().putString(KEY_LAST_DASHBOARD, url).apply()
    }

    private open inner class BaseClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            if (request.isForMainFrame) handleNavigation(request.url) else false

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
            if (loadError != null) hideError()
            progress.visibility = View.VISIBLE
            updateNav(); updateStatus()
        }

        override fun onPageFinished(view: WebView, url: String?) {
            pageLoading = false
            progress.visibility = View.GONE
            saveLastDashboard(url)
            CookieManager.getInstance().flush()
            updateNav()
            if (loadError == null) controller.onPageLoaded()
            updateStatus()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            saveLastDashboard(url); updateNav()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val desc = error.description?.toString().orEmpty()
            if (desc.contains("ERR_ABORTED")) return             // navigation handed off / superseded
            showError(
                if (network.online) "Chartink didn't respond ($desc). Check your connection and try again."
                else "You're offline. The page will reload when the connection returns.",
                request.url.toString(),
            )
        }

        override fun onSecureFail(url: String?) =
            showError("A secure connection to Chartink could not be established, so the page was not loaded.", url)

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val last = view.url ?: prefs.getString(KEY_LAST_DASHBOARD, null) ?: Config.HOME_URL
            container.removeView(view); view.destroy()
            webView = createWebView(popup = false).also { container.addView(it, 0); it.loadUrl(last) }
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
    }

    private open inner class BaseChrome : WebChromeClient() {
        private fun dialog(url: String?) = Uri.parse(url ?: "").host ?: "Chartink"

        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            if (isFinishing) { result.cancel(); return true }
            AlertDialog.Builder(this@MainActivity).setTitle(dialog(url)).setMessage(message)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }

        override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            if (isFinishing) { result.cancel(); return true }
            AlertDialog.Builder(this@MainActivity).setTitle(dialog(url)).setMessage(message)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }

        override fun onJsPrompt(view: WebView, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean {
            if (isFinishing) { result.cancel(); return true }
            val input = EditText(this@MainActivity).apply { setText(defaultValue) }
            AlertDialog.Builder(this@MainActivity).setTitle(dialog(url)).setMessage(message).setView(input)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm(input.text.toString()) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            return try {
                @Suppress("DEPRECATION")
                startActivityForResult(params.createIntent(), REQ_FILE)
                true
            } catch (_: ActivityNotFoundException) {
                fileCallback = null; callback.onReceiveValue(null); false
            }
        }
    }

    private inner class MainChrome : BaseChrome() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress.progress = newProgress
            progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
        }

        // Popups (e.g. payment / sign-in windows) open in an in-app dialog so window.opener keeps working.
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture || isFinishing) return false
            val popupView = createWebView(popup = true)
            val dlg = Dialog(this@MainActivity, android.R.style.Theme_DeviceDefault_Light_NoActionBar)
            dlg.setContentView(FrameLayout(this@MainActivity).apply { addView(popupView) })
            val entry = Pair(dlg, popupView)
            dlg.setOnDismissListener { popups.remove(entry); popupView.destroy(); updateStatus() }
            dlg.setOnKeyListener { d, key, ev ->
                if (key == KeyEvent.KEYCODE_BACK && ev.action == KeyEvent.ACTION_UP) {
                    if (popupView.canGoBack()) popupView.goBack() else d.dismiss()
                    true
                } else false
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = popupView
            resultMsg.sendToTarget()
            popups += entry
            dlg.show()
            updateStatus()
            return true
        }
    }

    private inner class PopupChrome : BaseChrome() {
        override fun onCloseWindow(window: WebView) {
            popups.firstOrNull { it.second === window }?.first?.dismiss()
        }
    }

    // ---- file upload / download --------------------------------------------------------------

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_FILE) {
            fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
        } else {
            @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        }
    }

    private fun startDownload(url: String, ua: String?, contentDisposition: String?, mime: String?) {
        if (!url.startsWith("http")) {
            Toast.makeText(this, "This kind of download isn't supported in the app", Toast.LENGTH_LONG).show(); return
        }
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDownload = arrayOf(url, ua, contentDisposition, mime)
            requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_STORAGE)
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
            getSystemService(DownloadManager::class.java).enqueue(req)
            Toast.makeText(this, "Downloading $name", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION") super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE) {
            val p = pendingDownload; pendingDownload = null
            if (p != null && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startDownload(p[0]!!, p[1], p[2], p[3])
            else if (p != null) Toast.makeText(this, "Storage permission is needed to save downloads", Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        const val KEY_LAST_DASHBOARD = "last_dashboard_url"
        const val REQ_FILE = 1001
        const val REQ_STORAGE = 1002
    }
}
```

---
### `res/raw/market_calendar.txt`
```text
# NSE equity-segment market calendar used ONLY to decide when the 30-second auto refresh runs.
# Regular session (built in): Mon-Fri 09:15-15:30 IST.
#
# Format (one entry per line, '#' starts a comment):
#   HOLIDAY yyyy-MM-dd <name>                     weekday closure
#   SPECIAL yyyy-MM-dd HH:mm HH:mm <name>         replaces that day's session (any weekday/weekend)
#
# 2026 weekday holidays per NSE's published list (verify against nseindia.com each year).
# Muhurat session (Sun 2026-11-08) has passed; add a SPECIAL line when NSE announces future ones.
# For years with no entries below the app falls back to plain Mon-Fri hours.
HOLIDAY 2026-01-26 Republic Day
HOLIDAY 2026-03-03 Holi
HOLIDAY 2026-03-26 Shri Ram Navami
HOLIDAY 2026-03-31 Shri Mahavir Jayanti
HOLIDAY 2026-04-03 Good Friday
HOLIDAY 2026-04-14 Dr. Baba Saheb Ambedkar Jayanti
HOLIDAY 2026-05-01 Maharashtra Day
HOLIDAY 2026-05-28 Bakri Id
HOLIDAY 2026-06-26 Muharram
HOLIDAY 2026-09-14 Ganesh Chaturthi
HOLIDAY 2026-10-02 Mahatma Gandhi Jayanti
HOLIDAY 2026-10-20 Dussehra
HOLIDAY 2026-11-10 Diwali-Balipratipada
HOLIDAY 2026-11-24 Prakash Gurpurb Sri Guru Nanak Dev
HOLIDAY 2026-12-25 Christmas
```
