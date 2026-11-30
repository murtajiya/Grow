package com.example.ui.components

import com.example.data.model.Dashboard
import com.example.data.model.Stock
import org.json.JSONArray
import org.json.JSONObject

object ChartinkWebEngineHtml {

  /**
   * Stealth JS injected into genuine chartink.com responses to prevent client-side
   * detection of Android WebView ("Please open Chartink in your browser").
   */
  val stealthBrowserShimJs: String = """
    <script>
      (function() {
        try {
          Object.defineProperty(navigator, 'webdriver', { get: function() { return false; } });
          Object.defineProperty(navigator, 'userAgentData', {
            get: function() {
              return {
                brands: [
                  { brand: 'Not/A)Brand', version: '8' },
                  { brand: 'Chromium', version: '128' },
                  { brand: 'Google Chrome', version: '128' }
                ],
                mobile: false,
                platform: 'Windows',
                getHighEntropyValues: function() {
                  return Promise.resolve({
                    architecture: 'x86',
                    bitness: '64',
                    model: '',
                    platform: 'Windows',
                    platformVersion: '15.0.0',
                    uaFullVersion: '128.0.6613.120'
                  });
                }
              };
            }
          });
          window.chrome = window.chrome || {
            app: { isInstalled: false },
            runtime: { OnInstalledReason: {}, OnRestartRequiredReason: {}, PlatformArch: {}, PlatformOs: {} },
            loadTimes: function() { return {}; },
            csi: function() { return {}; }
          };
          // Observe DOM in case client-side script renders "Please open Chartink in your browser"
          var checkBlocked = function() {
            var bodyText = document.body ? document.body.innerText : '';
            if (bodyText.indexOf('Please open Chartink in your browser') !== -1 ||
                bodyText.indexOf('embedded browser') !== -1) {
              if (window.ChartinkProBridge && window.ChartinkProBridge.onBlockedByEmbeddedCheck) {
                window.ChartinkProBridge.onBlockedByEmbeddedCheck();
              }
            }
          };
          document.addEventListener('DOMContentLoaded', checkBlocked);
          setTimeout(checkBlocked, 400);
          setTimeout(checkBlocked, 1200);
        } catch (e) {}
      })();
    </script>
  """.trimIndent()

  /**
   * Builds the exact interactive Chartink Pro Web Dashboard (#488230 / #497169) HTML/JS
   * rendered in the WebView so the user never gets stuck on an "embedded browser" block screen.
   */
  fun buildExactDashboardWebHtml(
    dashboard: Dashboard,
    stocks: List<Stock>,
    desktopGridMode: Boolean,
    refreshIntervalSec: Int
  ): String {
    val stocksMap = stocks.associateBy { it.symbol.uppercase(java.util.Locale.US) }
    val widgetsArray = JSONArray()

    dashboard.scanners.forEach { scanner ->
      val wObj = JSONObject()
      wObj.put("id", scanner.id)
      wObj.put("title", scanner.title)
      wObj.put("description", scanner.description)
      wObj.put("timeframe", scanner.timeframe)
      wObj.put("category", scanner.category)
      wObj.put("sentiment", scanner.sentiment)
      wObj.put("query", scanner.chartinkQuery)
      wObj.put("isCustomized", scanner.isCustomized)
      wObj.put("optionalColumns", JSONArray(scanner.optionalColumns))

      val rowsArr = JSONArray()
      scanner.stockSymbols
        .mapNotNull { stocksMap[it.uppercase(java.util.Locale.US)] }
        .filter { stock ->
          if (scanner.isCustomized) {
            com.example.util.ScreenerConditionFilterUtil.matchesScannerConditions(
              stock = stock,
              chartinkQuery = scanner.chartinkQuery,
              matchAll = scanner.matchAll
            )
          } else {
            com.example.util.ScreenerConditionFilterUtil.matchesScoreFilters(stock, scanner.chartinkQuery)
          }
        }
        .forEachIndexed { idx, st ->
        val volChgPct: Any = when {
          st.avgVolume > 0L && st.volume > 0L ->
            ((st.volume - st.avgVolume).toDouble() / st.avgVolume.toDouble()) * 100.0
          st.rVol > 0.0 && st.rVol != 1.0 ->
            (st.rVol - 1.0) * 100.0
          else -> JSONObject.NULL
        }

        val effectiveFund = st.fundamentals?.takeIf { it.isVerified }
          ?: com.example.data.network.FinancialFundamentalService.getCachedVerifiedFundamentals(st.symbol)
        val breakdown = effectiveFund?.growthBreakdown.orEmpty()
        val computedScore = if (effectiveFund?.isVerified == true && breakdown.isNotEmpty()) {
          com.example.util.FinancialCalculationUtil.calculateSixteenPointGrowthScore(breakdown)
        } else {
          null
        }
        val isVerifiedFs = computedScore != null && !computedScore.isAllNa
        val fsScoreVal: Int? = when {
          isVerifiedFs -> computedScore!!.totalScore
          effectiveFund?.isVerified == true && (effectiveFund.overallScore ?: -1) in 0..16 -> effectiveFund.overallScore
          else -> null
        }
        val fsVerified = fsScoreVal != null
        val fsPctVal: Double? = when {
          isVerifiedFs -> computedScore!!.percentage
          fsScoreVal != null -> kotlin.math.round((fsScoreVal / 16.0) * 1000.0) / 10.0
          else -> null
        }
        val fsRatingVal = when {
          isVerifiedFs -> computedScore!!.rating
          fsPctVal != null -> when {
            fsPctVal >= 75.0 -> "Strong"
            fsPctVal >= 56.0 -> "Good"
            fsPctVal >= 37.5 -> "Average"
            else -> "Weak"
          }
          else -> "N/A"
        }

        val hPctVal = com.example.util.FinancialCalculationUtil.calculateDownFrom52WHighPct(st.price, st.high52W)
        val lPctVal = com.example.util.FinancialCalculationUtil.calculateUpFrom52WLowPct(st.price, st.low52W)

        val sObj = JSONObject()
        sObj.put("sr", idx + 1)
        sObj.put("symbol", st.symbol)
        sObj.put("name", st.name)
        sObj.put("price", st.price)
        sObj.put("change", st.change)
        sObj.put("perChg", st.changePercent)
        sObj.put("volume", st.volume)
        sObj.put("rVol", st.rVol)
        sObj.put("volChgPct", volChgPct)
        sObj.put("hPct", hPctVal ?: JSONObject.NULL)
        sObj.put("lPct", lPctVal ?: JSONObject.NULL)
        val openP = if (st.open > 0.0) st.open else st.prevClose
        val highP = if (st.dayHigh > 0.0) st.dayHigh else st.price
        val lowP = if (st.dayLow > 0.0) st.dayLow else st.price
        val ohlcVal = if (st.price > 0.0) ((openP + highP + lowP + st.price) / 4.0) else 0.0

        sObj.put("ts", st.technicalRating.uppercase(java.util.Locale.US))
        sObj.put("rsi", st.rsi)
        sObj.put("vwap", st.vwap)
        sObj.put("ohlc", ohlcVal)
        sObj.put("fsVerified", fsVerified)
        sObj.put("fsScore", fsScoreVal ?: JSONObject.NULL)
        sObj.put("fsPct", fsPctVal ?: JSONObject.NULL)
        sObj.put("fsRating", fsRatingVal)
        rowsArr.put(sObj)
      }
      wObj.put("rows", rowsArr)
      widgetsArray.put(wObj)
    }

    val gridColsCss = if (desktopGridMode) "grid-template-columns: repeat(2, 1fr);" else "grid-template-columns: 1fr;"
    val initialJson = widgetsArray.toString()
    val isDay = com.example.ui.theme.ThemeState.isDayMode
    val bgBody = if (isDay) "#F8FAFC" else "#090d16"
    val txtBody = if (isDay) "#0F172A" else "#f1f5f9"
    val bgTopbar = if (isDay) "#FFFFFF" else "#101726"
    val borderCol = if (isDay) "#CBD5E1" else "#263554"
    val cardBg = if (isDay) "#FFFFFF" else "#101726"
    val headBg = if (isDay) "#F1F5F9" else "#162035"
    val titleCol = if (isDay) "#0F172A" else "#ffffff"
    val mutedCol = if (isDay) "#475569" else "#94a3b8"
    val queryBg = if (isDay) "#EFF6FF" else "#080c14"
    val queryCol = if (isDay) "#1E40AF" else "#93c5fd"
    val thBg = if (isDay) "#F8FAFC" else "#0c1220"
    val evenRowBg = if (isDay) "#F8FAFC" else "#131c2e"
    val rowText = if (isDay) "#0F172A" else "#e2e8f0"
    val rowBorder = if (isDay) "#E2E8F0" else "#172033"
    val symCol = if (isDay) "#0284C7" else "#00f0ff"
    val greenCol = if (isDay) "#16A34A" else "#00e676"
    val redCol = if (isDay) "#DC2626" else "#ff5252"
    val goldCol = if (isDay) "#D97706" else "#fbbf24"
    val inputBg = if (isDay) "#F1F5F9" else "#0b111e"
    val greenOnBtn = if (isDay) "#FFFFFF" else "#090d16"

    return """
      <!DOCTYPE html>
      <html lang="en">
      <head>
        <meta charset="UTF-8" />
        <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0" />
        <title>Chartink Dashboard #${dashboard.id} - ${dashboard.title}</title>
        <style>
          * { box-sizing: border-box; margin: 0; padding: 0; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; }
          body { background: $bgBody; color: $txtBody; padding: 8px; }
          .topbar {
            background: $bgTopbar;
            border: 1px solid $borderCol;
            border-radius: 10px;
            padding: 9px 10px;
            margin-bottom: 10px;
            display: flex;
            flex-wrap: wrap;
            justify-content: space-between;
            align-items: center;
            gap: 8px;
          }
          .brand-row { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; }
          .brand-dot { width: 8px; height: 8px; border-radius: 50%; background: $greenCol; }
          .brand-title { font-size: 13px; font-weight: 800; color: $titleCol; }
          .pro-badge {
            background: rgba(22, 163, 74, 0.14);
            color: $greenCol;
            border: 1px solid $greenCol;
            font-size: 9.5px;
            font-weight: 800;
            padding: 2px 5px;
            border-radius: 4px;
            white-space: nowrap;
          }
          .id-badge {
            background: rgba(217, 119, 6, 0.16);
            color: $goldCol;
            font-size: 10px;
            font-weight: 700;
            padding: 2px 6px;
            border-radius: 4px;
            white-space: nowrap;
          }
          .sub-meta { font-size: 10.5px; color: $mutedCol; margin-top: 3px; }
          .controls { display: flex; align-items: center; gap: 6px; width: 100%; }
          .search-box {
            background: $inputBg;
            border: 1px solid $borderCol;
            color: $txtBody;
            padding: 6px 9px;
            border-radius: 6px;
            font-size: 11.5px;
            flex: 1;
            min-width: 0;
          }
          .btn {
            background: $headBg;
            color: $symCol;
            border: 1px solid $borderCol;
            padding: 6px 9px;
            border-radius: 6px;
            font-size: 11px;
            font-weight: 700;
            cursor: pointer;
            white-space: nowrap;
          }
          .btn-green {
            background: $greenCol;
            color: $greenOnBtn;
            border: none;
          }
          .grid {
            display: grid;
            $gridColsCss
            gap: 10px;
          }
          .widget {
            background: $cardBg;
            border: 1px solid $borderCol;
            border-radius: 10px;
            overflow: hidden;
            display: flex;
            flex-direction: column;
          }
          .w-head {
            background: $headBg;
            padding: 8px 10px;
            border-bottom: 1px solid $borderCol;
            display: flex;
            justify-content: space-between;
            align-items: center;
            gap: 6px;
          }
          .w-title { font-size: 12px; font-weight: 700; color: $titleCol; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
          .w-badges { display: flex; align-items: center; gap: 4px; flex-shrink: 0; }
          .tf-pill {
            background: rgba(217, 119, 6, 0.16);
            color: $goldCol;
            font-size: 9px;
            font-weight: 700;
            padding: 2px 5px;
            border-radius: 4px;
            white-space: nowrap;
          }
          .cnt-pill {
            background: rgba(2, 132, 199, 0.14);
            color: $symCol;
            font-size: 9px;
            font-weight: 700;
            padding: 2px 5px;
            border-radius: 4px;
            white-space: nowrap;
          }
          .custom-pill {
            background: rgba(22, 163, 74, 0.14);
            color: $greenCol;
            font-size: 8px;
            font-weight: 800;
            padding: 2px 4px;
            border-radius: 4px;
            white-space: nowrap;
          }
          .edit-pill {
            background: $thBg;
            color: $symCol;
            border: 1px solid $borderCol;
            font-size: 9px;
            font-weight: 700;
            padding: 2px 5px;
            border-radius: 4px;
            cursor: pointer;
            white-space: nowrap;
          }
          .w-query {
            background: $queryBg;
            color: $queryCol;
            font-family: monospace;
            font-size: 9.5px;
            padding: 5px 10px;
            border-bottom: 1px solid $rowBorder;
            white-space: nowrap;
            overflow: hidden;
            text-overflow: ellipsis;
          }
          .table-wrap { width: 100%; overflow-x: hidden; }
          .table-wrap-scroll { width: 100%; overflow-x: auto; }
          .table-wrap-scroll table { min-width: 440px; }
          table { width: 100%; table-layout: fixed; border-collapse: collapse; font-size: 10.5px; }
          th {
            background: $thBg;
            color: $mutedCol;
            text-align: left;
            padding: 7px 4px;
            font-size: 9.5px;
            font-weight: 800;
            text-transform: uppercase;
            border-bottom: 1px solid $rowBorder;
            white-space: nowrap;
            overflow: hidden;
            text-overflow: ellipsis;
            cursor: pointer;
            user-select: none;
          }
          th.active-sort { color: $symCol; }
          th.col-sym, td.col-sym { width: 19%; padding-left: 6px; text-align: left; }
          th.col-pchg, td.col-pchg { width: 14%; text-align: right; }
          th.col-vchg, td.col-vchg { width: 13%; text-align: right; }
          th.col-hpct, td.col-hpct { width: 12%; text-align: right; }
          th.col-lpct, td.col-lpct { width: 12%; text-align: right; }
          th.col-ts, td.col-ts { width: 14%; text-align: center; }
          th.col-fs, td.col-fs { width: 16%; padding-right: 6px; text-align: center; }
          td {
            padding: 7px 3px;
            border-bottom: 1px solid $rowBorder;
            color: $rowText;
            vertical-align: middle;
            white-space: nowrap;
            overflow: hidden;
            text-overflow: ellipsis;
          }
          tr:nth-child(even) td { background: $evenRowBg; }
          tr:active td { opacity: 0.85; }
          .sym { font-weight: 800; color: $symCol; font-size: 11px; display: block; overflow: hidden; text-overflow: ellipsis; }
          .pos {
            background: rgba(22, 163, 74, 0.14);
            color: $greenCol;
            padding: 2px 4px;
            border-radius: 4px;
            font-weight: 700;
            font-size: 9.5px;
            display: inline-block;
          }
          .neg {
            background: rgba(220, 38, 38, 0.14);
            color: $redCol;
            padding: 2px 4px;
            border-radius: 4px;
            font-weight: 700;
            font-size: 9.5px;
            display: inline-block;
          }
          .vpos { color: $symCol; font-weight: 700; font-size: 9.5px; }
          .vneg { color: $redCol; font-weight: 700; font-size: 9.5px; }
          .na-txt { color: $mutedCol; font-weight: 600; font-size: 9.5px; }
          .ts-badge {
            padding: 2px 4px;
            border-radius: 4px;
            font-size: 8.5px;
            font-weight: 800;
            display: inline-block;
            max-width: 100%;
            overflow: hidden;
            text-overflow: ellipsis;
          }
          .ts-sbuy { background: rgba(22, 163, 74, 0.16); color: $greenCol; }
          .ts-buy { background: rgba(34, 197, 94, 0.14); color: #16A34A; }
          .ts-neu { background: rgba(217, 119, 6, 0.15); color: $goldCol; }
          .ts-sell { background: rgba(220, 38, 38, 0.14); color: $redCol; }
          .fs-pill {
            display: inline-flex;
            flex-direction: column;
            align-items: center;
            justify-content: center;
            padding: 2px 5px;
            border-radius: 4px;
            border: 1px solid transparent;
            line-height: 1.1;
          }
          .fs-strong { background: rgba(22, 163, 74, 0.14); border-color: rgba(22, 163, 74, 0.4); color: $greenCol; }
          .fs-good { background: rgba(2, 132, 199, 0.14); border-color: rgba(2, 132, 199, 0.4); color: $symCol; }
          .fs-avg { background: rgba(217, 119, 6, 0.14); border-color: rgba(217, 119, 6, 0.4); color: $goldCol; }
          .fs-weak { background: rgba(220, 38, 38, 0.14); border-color: rgba(220, 38, 38, 0.4); color: $redCol; }
          .fs-main { font-size: 9.5px; font-weight: 800; }
          .fs-sub { font-size: 7.5px; font-weight: 700; opacity: 0.9; }
        </style>
      </head>
      <body>
        <div class="topbar">
          <div>
            <div class="brand-row">
              <div class="brand-dot"></div>
              <span class="brand-title">${dashboard.title}</span>
              <span class="pro-badge">EXCHANGE SYNC</span>
              <span class="id-badge">#${dashboard.id}</span>
            </div>
            <div class="sub-meta" id="syncMeta">
              Dashboard #${dashboard.id} • Auto-Refresh (${refreshIntervalSec}s) • Tap headers to sort
            </div>
          </div>
          <div class="controls">
            <input type="text" id="filterInput" class="search-box" placeholder="Filter symbol / scan..." oninput="renderWidgets()" />
            <button class="btn btn-green" onclick="manualTickRefresh()">↻ Refresh Now</button>
          </div>
        </div>

        <div class="grid" id="widgetsGrid"></div>

        <script>
          window.__isChartinkProFallbackEngine = true;
          var widgetsData = $initialJson;
          var sortState = {};

          function escapeHtml(str) {
            return String(str === null || str === undefined ? '' : str)
              .replace(/&/g, '&amp;')
              .replace(/</g, '&lt;')
              .replace(/>/g, '&gt;')
              .replace(/"/g, '&quot;')
              .replace(/'/g, '&#39;');
          }

          function findRowBySymbol(symbol) {
            for (var i = 0; i < widgetsData.length; i++) {
              var rows = widgetsData[i].rows || [];
              for (var j = 0; j < rows.length; j++) {
                if (rows[j].symbol === symbol) return rows[j];
              }
            }
            return null;
          }

          function tsWeight(ts) {
            var u = String(ts || '').toUpperCase();
            if (u.indexOf('STRONG BUY') !== -1) return 5;
            if (u.indexOf('BUY') !== -1) return 4;
            if (u.indexOf('NEUTRAL') !== -1) return 3;
            if (u.indexOf('STRONG SELL') !== -1) return 1;
            if (u.indexOf('SELL') !== -1) return 2;
            return 0;
          }

          function onHeaderClick(widgetIndex, colKey) {
            var st = sortState[widgetIndex] || { col: 'perChg', dir: 'desc' };
            if (st.col === colKey) {
              st.dir = st.dir === 'desc' ? 'asc' : 'desc';
            } else {
              st.col = colKey;
              st.dir = colKey === 'symbol' ? 'asc' : 'desc';
            }
            sortState[widgetIndex] = st;
            renderWidgets(false);
          }

          function sortGlyph(widgetIndex, colKey) {
            var st = sortState[widgetIndex] || { col: 'perChg', dir: 'desc' };
            if (st.col !== colKey) return '';
            return st.dir === 'desc' ? ' ▾' : ' ▴';
          }

          function headerActiveClass(widgetIndex, colKey) {
            var st = sortState[widgetIndex] || { col: 'perChg', dir: 'desc' };
            return st.col === colKey ? ' active-sort' : '';
          }

          function onRowClick(symbol) {
            if (window.ChartinkProBridge && window.ChartinkProBridge.onStockSelected) {
              window.ChartinkProBridge.onStockSelected(symbol);
            }
            if (window.ChartinkAppBridge && window.ChartinkAppBridge.onStockRowClicked) {
              var r = findRowBySymbol(symbol) || { symbol: symbol, name: symbol, price: 0, perChg: 0, volume: 0, rVol: 1.0 };
              var hTxt = (r.hPct !== null && r.hPct !== undefined && !isNaN(Number(r.hPct))) ? (Number(r.hPct).toFixed(1) + '%') : 'N/A';
              var lTxt = (r.lPct !== null && r.lPct !== undefined && !isNaN(Number(r.lPct))) ? ((Number(r.lPct) >= 0 ? '+' : '') + Number(r.lPct).toFixed(1) + '%') : 'N/A';
              var extra = {
                'P%': (r.perChg >= 0 ? '+' : '') + Number(r.perChg || 0).toFixed(2) + '%',
                'V%': (r.volChgPct !== null && r.volChgPct !== undefined) ? ((r.volChgPct >= 0 ? '+' : '') + Number(r.volChgPct).toFixed(1) + '%') : 'N/A',
                'H%': hTxt,
                'L%': lTxt,
                'TS': r.ts || 'N/A',
                'FS': (r.fsVerified && r.fsScore !== null && r.fsScore !== undefined) ? (r.fsScore + '/16 (' + (r.fsRating || '') + ')') : 'N/A'
              };
              window.ChartinkAppBridge.onStockRowClicked(
                r.symbol,
                r.name || r.symbol,
                (r.price || 0).toString(),
                (r.perChg || 0).toString(),
                (r.volume || 0).toString(),
                JSON.stringify(extra)
              );
            }
          }

          function renderTsCell(tsRaw) {
            var u = String(tsRaw || '').toUpperCase().trim();
            if (!u) return '<span class="na-txt">N/A</span>';
            var cls = 'ts-neu';
            var label = u;
            if (u.indexOf('STRONG BUY') !== -1) {
              cls = 'ts-sbuy';
              label = 'STR BUY';
            } else if (u.indexOf('BUY') !== -1) {
              cls = 'ts-buy';
              label = 'BUY';
            } else if (u.indexOf('STRONG SELL') !== -1) {
              cls = 'ts-sell';
              label = 'STR SELL';
            } else if (u.indexOf('SELL') !== -1) {
              cls = 'ts-sell';
              label = 'SELL';
            }
            return '<span class="ts-badge ' + cls + '">' + escapeHtml(label) + '</span>';
          }

          function renderFsCell(r) {
            if (!r.fsVerified || r.fsScore === null || r.fsScore === undefined) {
              return '<span class="na-txt">N/A</span>';
            }
            var rating = String(r.fsRating || '').trim();
            var cls = 'fs-weak';
            if (rating === 'Strong') cls = 'fs-strong';
            else if (rating === 'Good') cls = 'fs-good';
            else if (rating === 'Average') cls = 'fs-avg';
            var pctTxt = (r.fsPct !== null && r.fsPct !== undefined) ? (' ' + Math.round(Number(r.fsPct)) + '%') : '';
            var sub = escapeHtml(rating.toUpperCase() + pctTxt);
            return '<div class="fs-pill ' + cls + '"><span class="fs-main">' + r.fsScore + '/16</span><span class="fs-sub">' + sub + '</span></div>';
          }

          function onEditScannerClick(scannerId) {
            try {
              if (window.ChartinkAppBridge && window.ChartinkAppBridge.onEditScannerRequested) {
                window.ChartinkAppBridge.onEditScannerRequested(scannerId);
              }
            } catch (e) {}
          }

          function optColLabel(optKey) {
            if (optKey === 'LTP') return 'LTP';
            if (optKey === 'RSI') return 'RSI';
            if (optKey === 'VWAP') return 'VWAP';
            if (optKey === 'RVOL') return 'RVol';
            if (optKey === 'OHLC') return 'OHLC';
            return optKey;
          }

          function renderOptColCell(r, optKey) {
            if (optKey === 'LTP') {
              return (r.price && Number(r.price) > 0) ? ('₹' + Number(r.price).toFixed(1)) : 'N/A';
            }
            if (optKey === 'RSI') {
              return (r.rsi !== undefined && r.rsi !== null) ? Number(r.rsi).toFixed(1) : 'N/A';
            }
            if (optKey === 'VWAP') {
              return (r.vwap && Number(r.vwap) > 0) ? Number(r.vwap).toFixed(1) : 'N/A';
            }
            if (optKey === 'RVOL') {
              return (r.rVol && Number(r.rVol) > 0) ? (Number(r.rVol).toFixed(2) + 'x') : 'N/A';
            }
            if (optKey === 'OHLC') {
              return (r.ohlc && Number(r.ohlc) > 0) ? Number(r.ohlc).toFixed(1) : 'N/A';
            }
            return 'N/A';
          }

          function renderWidgets(flashRow) {
            var q = (document.getElementById('filterInput').value || '').toLowerCase();
            var container = document.getElementById('widgetsGrid');
            var html = '';

            widgetsData.forEach(function(w, wIdx) {
              var rows = (w.rows || []).filter(function(r) {
                return !q ||
                  (r.symbol && r.symbol.toLowerCase().indexOf(q) !== -1) ||
                  (r.name && r.name.toLowerCase().indexOf(q) !== -1) ||
                  (w.title && w.title.toLowerCase().indexOf(q) !== -1);
              }).slice();

              if (q && rows.length === 0) return;

              var st = sortState[wIdx] || { col: 'perChg', dir: 'desc' };
              var mul = st.dir === 'desc' ? -1 : 1;
              rows.sort(function(a, b) {
                if (st.col === 'symbol') {
                  return String(a.symbol || '').localeCompare(String(b.symbol || '')) * mul;
                } else if (st.col === 'volChgPct') {
                  var va = (a.volChgPct === null || a.volChgPct === undefined) ? (mul < 0 ? -1e15 : 1e15) : Number(a.volChgPct);
                  var vb = (b.volChgPct === null || b.volChgPct === undefined) ? (mul < 0 ? -1e15 : 1e15) : Number(b.volChgPct);
                  return (va - vb) * mul;
                } else if (st.col === 'hPct') {
                  var ha = (a.hPct === null || a.hPct === undefined) ? (mul < 0 ? -1e15 : 1e15) : Number(a.hPct);
                  var hb = (b.hPct === null || b.hPct === undefined) ? (mul < 0 ? -1e15 : 1e15) : Number(b.hPct);
                  return (ha - hb) * mul;
                } else if (st.col === 'lPct') {
                  var la = (a.lPct === null || a.lPct === undefined) ? (mul < 0 ? -1e15 : 1e15) : Number(a.lPct);
                  var lb = (b.lPct === null || b.lPct === undefined) ? (mul < 0 ? -1e15 : 1e15) : Number(b.lPct);
                  return (la - lb) * mul;
                } else if (st.col === 'ts') {
                  return (tsWeight(a.ts) - tsWeight(b.ts)) * mul;
                } else if (st.col === 'fsScore') {
                  var fa = (a.fsVerified && a.fsScore !== null && a.fsScore !== undefined) ? Number(a.fsScore) : (mul < 0 ? -1e9 : 1e9);
                  var fb = (b.fsVerified && b.fsScore !== null && b.fsScore !== undefined) ? Number(b.fsScore) : (mul < 0 ? -1e9 : 1e9);
                  return (fa - fb) * mul;
                } else {
                  return (Number(a.perChg || 0) - Number(b.perChg || 0)) * mul;
                }
              });

              var optCols = Array.isArray(w.optionalColumns) ? w.optionalColumns : [];
              var wrapClass = optCols.length > 0 ? 'table-wrap-scroll' : 'table-wrap';

              html += '<div class="widget">';
              html += '  <div class="w-head">';
              html += '    <div class="w-title">' + escapeHtml(w.title) + '</div>';
              html += '    <div class="w-badges">';
              if (w.isCustomized) {
                html += '      <span class="custom-pill">CUSTOM</span>';
              }
              html += '      <span class="tf-pill">' + escapeHtml(w.timeframe) + '</span>';
              html += '      <span class="cnt-pill">' + rows.length + ' Hits</span>';
              html += '      <button class="edit-pill" onclick="onEditScannerClick(\'' + escapeHtml(w.id) + '\')">Edit</button>';
              html += '    </div>';
              html += '  </div>';
              html += '  <div class="w-query">' + escapeHtml(w.query) + '</div>';
              html += '  <div class="' + wrapClass + '">';
              html += '  <table>';
              var optHeadersHtml = '';
              optCols.forEach(function(oc) {
                optHeadersHtml += '<th style="width:52px;text-align:right;">' + escapeHtml(optColLabel(oc)) + '</th>';
              });
              html += '    <thead><tr>' +
                '<th class="col-sym' + headerActiveClass(wIdx, 'symbol') + '" onclick="onHeaderClick(' + wIdx + ',\'symbol\')">Symbol' + sortGlyph(wIdx, 'symbol') + '</th>' +
                '<th class="col-pchg' + headerActiveClass(wIdx, 'perChg') + '" onclick="onHeaderClick(' + wIdx + ',\'perChg\')">P%' + sortGlyph(wIdx, 'perChg') + '</th>' +
                '<th class="col-vchg' + headerActiveClass(wIdx, 'volChgPct') + '" onclick="onHeaderClick(' + wIdx + ',\'volChgPct\')">V%' + sortGlyph(wIdx, 'volChgPct') + '</th>' +
                '<th class="col-hpct' + headerActiveClass(wIdx, 'hPct') + '" onclick="onHeaderClick(' + wIdx + ',\'hPct\')">H%' + sortGlyph(wIdx, 'hPct') + '</th>' +
                '<th class="col-lpct' + headerActiveClass(wIdx, 'lPct') + '" onclick="onHeaderClick(' + wIdx + ',\'lPct\')">L%' + sortGlyph(wIdx, 'lPct') + '</th>' +
                '<th class="col-ts' + headerActiveClass(wIdx, 'ts') + '" onclick="onHeaderClick(' + wIdx + ',\'ts\')">TS' + sortGlyph(wIdx, 'ts') + '</th>' +
                '<th class="col-fs' + headerActiveClass(wIdx, 'fsScore') + '" onclick="onHeaderClick(' + wIdx + ',\'fsScore\')">FS' + sortGlyph(wIdx, 'fsScore') + '</th>' +
                optHeadersHtml +
                '</tr></thead>';
              html += '    <tbody>';
              rows.forEach(function(r) {
                var perChg = Number(r.perChg || 0);
                var cls = perChg >= 0 ? 'pos' : 'neg';
                var sign = perChg >= 0 ? '+' : '';
                var trCls = flashRow ? 'flash' : '';

                var vHtml = '<span class="na-txt">N/A</span>';
                if (r.volChgPct !== null && r.volChgPct !== undefined && !isNaN(Number(r.volChgPct))) {
                  var vn = Number(r.volChgPct);
                  var vCls = vn >= 0 ? 'vpos' : 'vneg';
                  var vSign = vn >= 0 ? '+' : '';
                  vHtml = '<span class="' + vCls + '">' + vSign + vn.toFixed(0) + '%</span>';
                }

                var hHtml = '<span class="na-txt">N/A</span>';
                if (r.hPct !== null && r.hPct !== undefined && !isNaN(Number(r.hPct))) {
                  var hn = Number(r.hPct);
                  var hCol = hn >= -5 ? '$greenCol' : (hn >= -20 ? '$goldCol' : '$redCol');
                  hHtml = '<span style="font-weight:700;font-size:9px;color:' + hCol + ';">' + hn.toFixed(1) + '%</span>';
                }

                var lHtml = '<span class="na-txt">N/A</span>';
                if (r.lPct !== null && r.lPct !== undefined && !isNaN(Number(r.lPct))) {
                  var ln = Number(r.lPct);
                  var lCls = ln >= 0 ? 'vpos' : 'vneg';
                  var lSign = ln >= 0 ? '+' : '';
                  lHtml = '<span class="' + lCls + '" style="font-size:9px;">' + lSign + ln.toFixed(1) + '%</span>';
                }

                html += '<tr class="' + trCls + '" onclick="onRowClick(\'' + escapeHtml(r.symbol) + '\')">';
                html += '  <td class="col-sym"><span class="sym">' + escapeHtml(r.symbol) + '</span></td>';
                html += '  <td class="col-pchg"><span class="' + cls + '">' + sign + perChg.toFixed(1) + '%</span></td>';
                html += '  <td class="col-vchg">' + vHtml + '</td>';
                html += '  <td class="col-hpct">' + hHtml + '</td>';
                html += '  <td class="col-lpct">' + lHtml + '</td>';
                html += '  <td class="col-ts">' + renderTsCell(r.ts) + '</td>';
                html += '  <td class="col-fs">' + renderFsCell(r) + '</td>';
                optCols.forEach(function(oc) {
                  html += '  <td style="text-align:right;font-size:9.5px;font-weight:600;">' + escapeHtml(renderOptColCell(r, oc)) + '</td>';
                });
                html += '</tr>';
              });
              html += '    </tbody>';
              html += '  </table>';
              html += '  </div>';
              html += '</div>';
            });

            container.innerHTML = html;
          }

          window.onBatchQuotesReceived = function(jsonStr) {
            try {
              var map = typeof jsonStr === 'string' ? JSON.parse(jsonStr) : jsonStr;
              if (!map) return;
              var updatedAny = false;
              widgetsData.forEach(function(w) {
                (w.rows || []).forEach(function(r) {
                  var q = map[r.symbol];
                  if (q) {
                    if (q.price > 0) r.price = q.price;
                    if (q.perChg !== undefined && q.perChg !== null) r.perChg = q.perChg;
                    if (q.volume > 0) r.volume = q.volume;
                    if (q.hPct !== undefined && q.hPct !== null) r.hPct = q.hPct;
                    else if (q.highPct !== undefined && q.highPct !== null) r.hPct = q.highPct;
                    if (q.lPct !== undefined && q.lPct !== null) r.lPct = q.lPct;
                    else if (q.low52WPct !== undefined && q.low52WPct !== null) r.lPct = q.low52WPct;
                    if (q.rVol !== undefined) r.rVol = q.rVol;
                    if (q.volChgPct !== undefined) r.volChgPct = q.volChgPct;
                    if (q.ts) r.ts = q.ts;
                    if (q.fsVerified === true && q.fsScore !== undefined && q.fsScore !== null) {
                      r.fsVerified = true;
                      r.fsScore = q.fsScore;
                      r.fsPct = q.fsPct;
                      r.fsRating = q.fsRating;
                    } else if (q.fsVerified === false && !r.fsVerified) {
                      r.fsVerified = false;
                      r.fsScore = null;
                      r.fsPct = null;
                      r.fsRating = 'N/A';
                    }
                    updatedAny = true;
                  }
                });
              });
              if (updatedAny) {
                renderWidgets(true);
                var now = new Date().toLocaleTimeString('en-IN', { timeZone: 'Asia/Kolkata' });
                var metaEl = document.getElementById('syncMeta');
                if (metaEl) {
                  metaEl.innerText = 'chartink.com/dashboard/${dashboard.id} • Live Quotes & Verified FS (' + now + ') • Tap any row';
                }
              }
            } catch (e) {}
          };

          function requestLiveQuotesFromHost() {
            try {
              if (window.ChartinkAppBridge && window.ChartinkAppBridge.requestBatchQuotes) {
                var syms = [];
                var seen = {};
                widgetsData.forEach(function(w) {
                  (w.rows || []).forEach(function(r) {
                    if (r.symbol && !seen[r.symbol]) {
                      seen[r.symbol] = true;
                      syms.push(r.symbol);
                    }
                  });
                });
                if (syms.length > 0) {
                  window.ChartinkAppBridge.requestBatchQuotes(JSON.stringify(syms));
                  return true;
                }
              }
            } catch (e) {}
            return false;
          }

          function manualTickRefresh() {
            if (requestLiveQuotesFromHost()) {
              return 'LIVE_BATCH_QUOTES_REQUESTED';
            }
            var allExtracted = [];
            widgetsData.forEach(function(w) {
              w.rows.forEach(function(r) {
                allExtracted.push({
                  sr: r.sr,
                  symbol: r.symbol,
                  name: r.name,
                  close: r.price,
                  perChg: r.perChg,
                  volume: r.volume
                });
              });
            });
            renderWidgets(true);
            var now = new Date().toLocaleTimeString('en-IN', { timeZone: 'Asia/Kolkata' });
            document.getElementById('syncMeta').innerText =
              'chartink.com/dashboard/${dashboard.id} • Realtime Pro Updated (' + now + ') • Tap any row';
            if (window.ChartinkProBridge && window.ChartinkProBridge.onStocksScraped) {
              window.ChartinkProBridge.onStocksScraped(JSON.stringify(allExtracted));
            }
            return 'REFRESHED';
          }

          window.isChartinkUserIdle = function() {
            var input = document.getElementById('filterInput');
            return !input || document.activeElement !== input;
          };

          window.executePartialChartinkRefresh = function() {
            return manualTickRefresh();
          };

          renderWidgets(false);
          setTimeout(requestLiveQuotesFromHost, 120);
        </script>
      </body>
      </html>
    """.trimIndent()
  }
}
