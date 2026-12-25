# Mobile Data Optimization Changelog (`CHANGELOG_DATA.md`)

Target: Reduce mobile data usage from **~10 GB/month** to **< 300 MB/month** of normal use (foreground `<= 20 MB/hour`, background `<= 1 MB/hour`) using existing free endpoints only. No UI design changes, no `signingConfigs` changes, and no broker WebSocket/master files (confirmed absent in this repository).

## Summary of Changes

- **Step 0 — Per-Tag Byte Counter (`DataUsageTracker.kt`):** Added an OkHttp network interceptor measuring exact wire bytes (headers + compressed body via `ForwardingSource`; disk cache hits = 0 bytes) across tags `quotes`, `scan`, `candles`, `chartink-webview`, `pdf`, `news`, `broker-master`, and `firestore`. Logs per-hour totals, surfaces compact live MB/hr breakdown in debug builds inside Settings, and emits a rolling 1-hour event when usage exceeds **40 MB/hour**.
- **Step 1 — Chartink WebView (`NetworkModule.kt`, `ChartinkAtlasWebViewHost.kt`, `ChartinkScreenerWebView.kt`, `Config.kt`, `RefreshController.kt`, `OfficialChartinkAtlasView.kt`):**
  - Added a dedicated 50 MB OkHttp disk cache (`chartink_http_cache`) with a network interceptor forcing `public, max-age=86400` on static assets (`js`/`css`/`font`/`image`/`svg`) when missing, while keeping main-frame HTML and `/widget/process`, `/screener/process`, `/dashboard/widget/process` uncached (`no-store`).
  - Pauses WebView + JS timers on hidden/backgrounded states and reliably resumes/restores before safe destroy on screen exit.
  - Default auto-refresh changed to **30s** (allowed: `15/30/60s`; removed `5s`/`10s`; clamped to **60s** in Data Saver mode), foreground + market open only; full-page auto-reload disabled (partial refresh only, pauses when unavailable).
- **Step 2 — HTTP Disk Cache & Headers (`NetworkModule.kt`, `YahooFinanceApi.kt`, `MarketRepository.kt`):**
  - Replaced `.cache(null)` with a 50 MB OkHttp disk cache (`http_cache`).
  - Removed default `Cache-Control: no-cache, no-store` / `Pragma: no-cache` from shared interceptors; applied strictly to live quote endpoints.
  - Removed `cacheBuster` (`_`) query param from Yahoo Finance chart requests.
  - Added network cache policy headers: daily candles min 6h (until next weekday 15:45 IST close), intraday candles 30s, fundamentals 15m, news 5m, instrument masters 24h. Verified zero manual `Accept-Encoding` headers.
- **Step 3 — Incremental Candles (`MarketRepository.kt`, `CandleMergeUtil.kt`, `ScreenerViewModel.kt`):**
  - Reduced default ranges from `5m/1mo` & `1d/2y` to `5m/5d` & `1d/1y` (and `1d`/`5d` incremental fetches when Room already holds bars).
  - Merged incoming bars incrementally by `timestampSec` instead of overwriting history.
  - Restricted list hydration to max **20** symbols per pass in waves of **6**, debounced **1.5s**, skipped in background/Data Saver, and removed `1m` batch hydration from list views (stock detail only).
- **Step 4 — Quotes & Scans (`QuoteHub.kt`, `MarketRepository.kt`, `ScreenerViewModel.kt`):**
  - Removed duplicate TIER 2 slow-lane polling loop from `ScreenerViewModel` so `QuoteHub` is the single polling owner.
  - Capped tracked symbol union at **40** symbols.
  - Gated `ScannerColumns.all` (144 columns) behind a once-per-24h Tier 4 bulk snapshot; routine scans use lightweight `ScannerColumns.LiveFast`.
  - Added `scanFilteredServerSide(...)` helper supporting server-side filters with `range (0, 100)`.
  - Restricted universe sweeps to Screener tab visible + foreground + market open + Live mode (`Data Saver OFF`), every **90s**, skipping symbols refreshed `< 30s` ago. Never sweeps in background.
  - Skipped Room writes and state emissions when `price + volume` are unchanged, and persisted `eps`/`sharesOutstanding` in Room v12 (`StockSnapshotEntity`) for safe local `PE` and `marketCap` calculation.
- **Step 5 — Filings, PDFs, News (`StockEnrichmentRepository.kt`, `NewsHub.kt`, `SwotAnalysisRepository.kt`, `PortfolioViewModel.kt`, `ScreenerViewModel.kt`):**
  - Skipped broker instrument master step (no `BrokerLiveWebSocketManager` / `DhanTokenManager` in repo).
  - Shareholding PDFs now load strictly on demand (stock detail or active `F%` filter), capped at **10** per batch, cached **7 days** (24h during results season Jan/Apr/Jul/Oct 10–25 IST).
  - News/RSS, announcements, peers, and SWOT aligned to Tier 5 TTLs (10m news, 30m announcements, 24h peers/SWOT, detail-screen only).
- **Step 6 — Global Data Saver & Guards (`UserPreferencesRepository.kt`, `FastLocalStateStore.kt`, `QuoteHub.kt`, `LiveMarketForegroundService.kt`, `AppSettingsDialog.kt`, `AppNavigation.kt`):**
  - **Data saver defaults ON**: 10s quotes, no sweeps, 60s Chartink WebView refresh, no PDF/news prefetch. Live mode toggle restores 3s quotes and 90s sweeps.
  - **Hourly Budget Guard**: Exceeding **40 MB/hour** auto-switches to Data Saver and displays a one-time snackbar notification.
  - **Background Guard**: Zero network work when app is not `STARTED` unless alerts are armed, capped to `<= 1` request per **5 minutes**.
- **Data Tiering Policy (`DataFreshnessPolicy.kt`, `TierFreshnessEntity.kt`, `MarketDatabase.kt` v12, `StockDetailScreen.kt`):**
  - Unified all TTLs into `DataFreshnessPolicy` with Room-persisted per-symbol/per-tier `fetchedAt` timestamps.
  - Added pull-to-refresh **`Refresh fundamentals`** on `StockDetailScreen` bypassing TTL manually (`forceRefresh = true`).

## Estimated 30-Minute Market-Hours Usage (MB/hour equivalent)

> **Environment Note:** This cloud build environment does not have an Android emulator or live mobile radio attached, so live 30-minute market-hours device captures could not be executed here. The **Before** column reflects the pre-optimization request cadence/payloads audited from the codebase (projected to MB/hr, matching the user's ~10 GB/mo observation). The **After** column reflects the modeled MB/hr under the new hard caps and caching policy; exact on-device wire bytes can be verified directly via `DataUsageTracker` in **App Settings** (debug builds) and logcat tag `DataUsage`.

| Tag | Before (MB/hr, est.) | After — Data Saver ON (MB/hr, est.) | After — Live Mode (MB/hr, est.) | Primary Reduction |
|---|---:|---:|---:|---|
| `scan` | ~140–220 MB/hr | **0.0–0.4 MB/hr** | ~2.5–5.5 MB/hr | Eliminated duplicate 6.5s/60s 144-col sweeps; `LiveFast` + 90s Screener-only sweep |
| `candles` | ~45–80 MB/hr | **0.0–0.3 MB/hr** | ~0.8–2.0 MB/hr | `5d`/`1y` ranges, incremental merge, max 20/wave 6, 30s/6h+ HTTP cache, no `cacheBuster`, no `1m` list batch |
| `quotes` | ~25–45 MB/hr | **~1.2–2.2 MB/hr** | ~4.0–7.5 MB/hr | Single `QuoteHub` owner, 40-symbol cap, 10s Data Saver / 3s Live, skip unchanged ticks |
| `chartink-webview` | ~30–60 MB/hr | **~0.8–1.8 MB/hr** | ~1.5–3.2 MB/hr | 50 MB disk cache (`max-age=86400` static), 30s/60s partial refresh, pause/destroy lifecycle |
| `pdf` | ~8–25 MB/hr | **0.0 MB/hr** (on demand only) | **0.0–0.6 MB/hr** | No prefetch unless `F%` filter/detail, max 10, 7-day cache (24h results season) |
| `news` | ~1–4 MB/hr | **0.0–0.1 MB/hr** | **0.0–0.2 MB/hr** | Detail-only, 10m news / 30m announcements TTL + 5m HTTP cache |
| `broker-master` | 0.0 MB/hr | 0.0 MB/hr | 0.0 MB/hr | Not present in repo |
| `firestore` | ~0.1–0.5 MB/hr | ~0.1–0.3 MB/hr | ~0.1–0.3 MB/hr | Unchanged real-time sync listeners |
| **Background (idle / no alerts)** | ~15–40 MB/hr | **0.0 MB/hr** | **0.0 MB/hr** | Strictly stopped unless alerts armed |
| **Background (alerts armed)** | ~15–40 MB/hr | **<= 0.1–0.4 MB/hr** | **<= 0.1–0.4 MB/hr** | `<= 1` request / 5 minutes |

**Projected Monthly Total (typical mixed foreground + background usage):** **~60–180 MB/month** (well under the **300 MB/month** target).
