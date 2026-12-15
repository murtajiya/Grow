# Grow Performance, Battery, Widget & APK Size Changelog

## 1. Live Data Delay & Network Consolidation

### Polling Intervals — Before vs. After

| Component / Path | Before | After |
|---|---|---|
| Screener Fast Lane | `delay(3.5s)` **before** first poll, then 3.5s (10s on Broker WS) | Removed duplicate loop; observes `QuoteHub` (**poll first**, then **3s** open / **15s** Broker WS safety net / **30s** closed / **paused** in background) |
| Portfolio Live Polling | Separate `20s` loop in `PortfolioViewModel` (`LIVE_PORTFOLIO_POLL_MS`) | Removed duplicate loop; observes `QuoteHub` (**3s** open / **15s** Broker WS / **30s** closed / **paused** in background) |
| Watchlist Live Updates | Indirect via Screener fast lane / 5m scan | Directly included in `QuoteHub` tracked union (**3s** open) |
| NSE Bulk Quote Throttle (`REALTIME_NSE_BULK_MIN_INTERVAL_MS`) | `15,000 ms` (15s) | `3,000 ms` (3s) |
| Full Universe Scan (`FULL_SCAN_INTERVAL_MS` / Slow Lane) | `300,000 ms` (5 min) / `45s–60s` blocking batch | `60,000 ms` (60s) while Screener tab is visible & market open (`300s` otherwise), with progressive `onChunkReady` chunk emission |
| HTTP Client (`NetworkModule`) | Shared OkHttpClient with 10s+ timeouts & default retries | Single shared `OkHttpClient`: HTTP/2 + HTTP/1.1, `ConnectionPool(5, 2m)`, transparent gzip, `connectTimeout = 4s`, `readTimeout = 6s`, `retryOnConnectionFailure(false)`, max 1 retry with 500ms backoff |
| In-Flight Request Deduplication | None across screens | `CompletableDeferred` coalescing keyed by sorted symbol set + timeframe in `QuoteHub` |
| Room / DataStore Persistence | Unconditional Room rewrite every 60s even with unchanged prices | Change-only writes (skips DB write if LTP, `% change`, volume, and fundamentals are unchanged) |
| Price Freshness UI | No per-row timestamp/stale badge | Compact `HH:mm:ss IST` timestamp + amber stale indicator when quote is `> 60s` old or cached |

### Concurrent Polling Loops — Before vs. After

| Mode | Before | After |
|---|---|---|
| Foreground (App STARTED, Screen ON) | **3–4 concurrent HTTP loops** (Screener Fast Lane + Screener Slow Lane + Portfolio 20s + FGS 30s) | **1 unified `QuoteHub` fast-quote loop** (polls UNION of visible Screener + Portfolio + Watchlist + Price Alerts + Open Chart + Notification Watchlist/History + Atlas symbols) + 1 Screener-only 60s slow universe scan |
| Background (App STOPPED, default settings) | Auto-started `LiveMarketForegroundService` (30s loop) + active Broker WebSocket + live Chartink WebView JS timers | **0 foreground-service loops** (opt-in default OFF); Broker WebSocket paused on `ProcessLifecycleOwner.onStop`; Chartink WebView paused on background & destroyed on leaving Atlas tab; only 15m battery-safe WorkManager checks |

---

## 2. Background Battery Drain Fixes

- **Opt-in Foreground Service:** `LiveMarketForegroundService` is now **OFF by default** behind Settings toggle `"Live background sync (uses more battery)"` (`FastLocalStateStore` + `UserPreferencesRepository`). `MarketBootAndUpdateReceiver` no longer calls `startForegroundService` on `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` (Android 15 compliant); it only refreshes cached widgets and re-schedules WorkManager.
- **Adaptive FGS Cadence (when user explicitly opts in):**
  - Screen ON & Market Open: `30s`
  - Screen OFF & Market Open: `120s` polling **only** active price alerts & armed screener symbols, with a `300s` (5 min) full-universe sweep only if armed screeners exist
  - Power Save mode or Battery `< 15%` (not charging): `300s` (5 min)
  - Offline / Device Idle (Doze) / Market Closed: skips network calls completely
  - Foreground notification updates throttled to `>= 5 min` and only when notification text actually changes
  - Android 15 `onTimeout(startId, fgsType)` stops service cleanly
- **Broker WebSocket Lifecycle:** `GrowApplication` pauses `BrokerLiveWebSocketManager` on `ProcessLifecycleOwner.onStop` and resumes on `onStart`.
- **Chartink Atlas WebView Lifecycle:** Paused on background (`onPause` + `pauseTimers`), and destroyed on leaving the Atlas tab (`onDispose -> destroyChartinkHost()`).
- **WorkManager Alerts:** `ScreenerAlertWorker` runs on a 15-minute `PeriodicWorkRequest` constrained to `NetworkType.CONNECTED` + `setRequiresBatteryNotLow(true)` and exits early outside market hours.

---

## 3. Home-Screen Widget Refresh Architecture (No FGS Dependency)

- **Deleted Dead Glance Code:** Removed `PortfolioGlanceWidget.kt` and commented out `androidx-glance-appwidget` & `androidx-glance-material3`. The widget uses native `RemoteViews` (`PortfolioHoldingsWidgetProvider` + `PortfolioWidgetRemoteViewsService`).
- **Complete Refresh Path:**
  1. **Foreground App Push:** Whenever `QuoteHub` detects a price change on any portfolio holding, it pushes an updated snapshot to `PortfolioWidgetDataStore` and notifies pinned widgets (throttled to `<= 5s`).
  2. **Screen Unlock / Screen-On (No FGS):** `GrowApplication` receives `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT`. If pinned widgets exist and market is open, it enqueues an immediate `PortfolioWidgetRefreshWorker` (`forceRefresh = true`) and schedules a `60s` inexact `AlarmManager.setAndAllowWhileIdle` tick (`WidgetAlarmScheduler` -> non-exported `WidgetTickReceiver`), which is cancelled immediately on `ACTION_SCREEN_OFF`. Zero exact-alarm permission required.
  3. **Periodic WorkManager Heartbeat Guard:** `PortfolioWidgetRefreshWorker` (15m periodic + immediate requests) tracks `lastWidgetSyncMillis` in `PortfolioWidgetDataStore` and skips redundant network work only when `now - lastWidgetSyncMillis < 90s` (no longer tied to `LiveMarketForegroundService.isRunning()`).
  4. **Manual Widget Tap:** Widget refresh icon triggers `fetchAndPushLivePortfolio` wrapped in an `8s` `withTimeoutOrNull` guard so the refresh spinner never hangs.
  5. **Widget Header Status:** Displays `"Updated HH:mm:ss"` (muted tint if `> 2 min` stale), `"Syncing…"` while refreshing, and `"Market closed"` outside NSE/BSE market hours.

---

## 4. Release APK Size Reduction

### Exact Measured Release APK Size (Before vs. After)

| Metric | Before (Baseline) | After (Optimized) | Delta |
|---|---:|---:|---:|
| **`app-release.apk` Total Size** | **13,207,407 B (12.60 MB)** | **5,205,059 B (4.96 MB)** | **-8,002,348 B (-7.63 MB / -60.6%)** |
| `classes.dex` (compressed / raw) | 5,142,903 B / 11,238,244 B | 4,563,919 B / 9,832,000 B | -578,984 B (-11.3%) |
| `resources.arsc` | 424,072 B | 38,376 B | -385,696 B (-90.9%) |
| `org/bouncycastle/pqc/**` (via pdfbox) | 4,138,070 B | 0 B | -4,138,070 B (-100%) |
| `assets/com/tom_roush/{pdfbox,fontbox}/**` | ~1,800,000 B | 0 B | -~1,800,000 B (-100%) |
| Drawable images (`ic_pulse_logo` + `img_watchlist_empty`) | 792,048 B (2 JPGs) | 15,747 B (2 WebPs: 3.8 KB + 12 KB) | -776,301 B (-98.0%) |

### Key APK Size Changes
- **PDFBox Choice:** Dropped `com.tom-roush:pdfbox-android` completely (saving **~6.5+ MB** across BouncyCastle PQC `.properties` tables, CJK CMaps, LiberationSans TTF, and ~580 KB of DEX). In-app PDF viewing already used Android's native `PdfRenderer`, and `PdfTextExtractor` now uses a zero-dependency pure-Kotlin FlateDecode + literal/hex/UTF-16BE PDF text-stream parser.
- **Narrowed `app/proguard-rules.pro`:** Removed all 7 broad package keep rules (`com.example.data.remote.**`, `com.example.data.network.**`, `com.example.data.firebase.**`, `com.example.chartink.**`, `com.example.widget.**`, `com.example.service.**`, `com.example.notifications.**`), enabled `-repackageclasses ''` and `-allowaccessmodification`, and retained strictly scoped rules for `@JsonClass` / `JsonAdapter`, `@Serializable` / `$$serializer`, `@JavascriptInterface`, Room `@Entity`/`@Dao`/`RoomDatabase`, Firestore `@IgnoreExtraProperties`/`@PropertyName`/`@DocumentId`/`@ServerTimestamp`, Retrofit `@retrofit2.http.*`, and `ListenableWorker`.
- **Debug-Only App Check Split:** Moved `firebase-appcheck-debug` to `debugImplementation` via build-type-specific `AppCheckProviderInstaller.kt` (`src/debug` vs. `src/release`).
- **Removed Unused Glance Dependencies:** Commented out `androidx.glance.appwidget` and `androidx.glance.material3`.
- **Resource & Packaging Trimming:** Added `androidResources { localeFilters += listOf("en", "hi") }`, `packaging.resources.excludes` (META-INF licenses/versions/kotlin_module, `DebugProbesKt.bin`, `.kotlin_builtins`, `org/bouncycastle/pqc/**`, `google/protobuf/*.proto`), deleted unused `colors.xml` (7 unused template colors), and removed 7 unused strings from `strings.xml`.

### Top 10 Largest Entries in Final `app-release.apk` (5,205,059 B / 4.96 MB)

1. `classes.dex` — `4,563,919 B` (raw `9,832,000 B`)
2. `okhttp3/internal/publicsuffix/publicsuffixes.gz` — `41,409 B` (raw `41,394 B`)
3. `resources.arsc` — `38,376 B` (raw `38,376 B`)
4. `res/o-.png` — `32,653 B` (raw `32,653 B`)
5. `res/Gc.png` — `31,812 B` (raw `31,812 B`)
6. `res/SR.ttf` — `31,482 B` (raw `66,592 B`)
7. `res/zy.ttf` — `27,708 B` (raw `57,404 B`)
8. `res/fO.png` — `20,407 B` (raw `20,407 B`)
9. `res/RJ.png` — `20,276 B` (raw `20,276 B`)
10. `res/jj.ttf` — `15,338 B` (raw `29,468 B`)
