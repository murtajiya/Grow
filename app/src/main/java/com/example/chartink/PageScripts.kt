package com.example.chartink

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

    var INC = /refresh|reload|fa-sync|fa-redo|fa-rotate-(left|right)|arrow-clockwise|arrow-repeat|arrow-counterclockwise|\bsync\b|autorenew|\brun\s*scan\b/i;
    var RUN_SCAN_TEXT = /^\s*run\s*scan\s*$/i;
    var EXC = /auto[-_ ]?refresh|refresh[-_ ]?(interval|rate|every|setting|option|toggle|switch)|refreshing|\bspin|loading|disabled|toggle|switch|dropdown|setting|checkbox|interval/i;
    var BAD_ANCESTOR = 'nav, footer, .navbar, [role="navigation"], .modal, .dropdown-menu, [role="menu"]';

    function cls(el) { var c = el.className; if (c && typeof c !== 'string') c = c.baseVal || ''; return c || ''; }
    function sig(el) {
      var s = [el.getAttribute('title'), el.getAttribute('aria-label'), el.getAttribute('data-original-title'),
               el.getAttribute('data-bs-original-title'), el.getAttribute('data-tooltip'), el.getAttribute('data-title'),
               el.id, el.getAttribute('name'), cls(el)].join(' ');
      var t = (el.tagName || '').toLowerCase();
      if (t === 'button' || t === 'a' || t === 'span') { var tx = (el.textContent || '').trim(); if (tx.length <= 24) s += ' ' + tx; }
      return s;
    }
    function ok(el) {
      if (!el || el.disabled || el.getAttribute('aria-disabled') === 'true') return false;
      var t = (el.tagName || '').toLowerCase();
      if (t === 'input' || t === 'select' || t === 'textarea') return false;
      if (t === 'button' && (el.getAttribute('type') || '').toLowerCase() === 'submit') {
        var btnText = (el.textContent || '').trim();
        if (!RUN_SCAN_TEXT.test(btnText)) return false;
      }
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
      }, idx * 50);
    });
    var iv = setInterval(function () {
      var now = Date.now();
      var allAttempted = S.attempted >= targets.length;
      if (now - S.started > 5000 || (allAttempted && now - S.lastActivity > 550)) { clearInterval(iv); finish(); }
    }, 150);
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

    private const val GROW_BRIDGE_TEMPLATE = """
(function (INTERCEPT_CLICKS) {
  try {
    if (window.location.protocol !== 'https:' || !/(^|\.)chartink\.com$/i.test(window.location.hostname || '')) {
      return 'IGNORED_ORIGIN';
    }
    window.__growInterceptClicks = !!INTERCEPT_CLICKS;

    var TICKER_RE = /^[A-Z0-9&-]{1,20}$/;

    function normalizeSymbol(raw) {
      if (!raw) return null;
      var s = String(raw).trim();
      try { s = decodeURIComponent(s); } catch (e) {}
      s = s.replace(/\.html?$/i, '').replace(/^(NSE|BSE):/i, '').replace(/\.(NS|BO)$/i, '').trim().toUpperCase();
      if (!TICKER_RE.test(s)) return null;
      return s;
    }

    function extractSymbolFromHref(href) {
      if (!href) return null;
      try {
        var u = new URL(href, window.location.origin);
        if (!/(^|\.)chartink\.com$/i.test(u.hostname || '')) return null;
        var path = u.pathname || '';
        var qSym = u.searchParams.get('symbol') || u.searchParams.get('nsecode') || u.searchParams.get('stock');
        if (qSym && (/\/stocks/i.test(path) || /\/fundamentals/i.test(path))) {
          return normalizeSymbol(qSym);
        }
        var m = path.match(/^\/(?:stocks|stocks-new|fundamentals)\/([^\/?#]+?)(?:\.html?)?$/i);
        if (m && m[1]) {
          var cand = m[1];
          if (/^(index|home|new|all|screener)$/i.test(cand)) return null;
          return normalizeSymbol(cand);
        }
      } catch (e) {}
      return null;
    }

    function openNativeChart(sym) {
      if (!sym) return;
      if (window.GrowChartBridge && typeof window.GrowChartBridge.openStockChart === 'function') {
        try { window.GrowChartBridge.openStockChart(sym); } catch (e) {}
      }
    }

    function ensureMobileViewport() {
      var vp = document.querySelector('meta[name="viewport"]');
      if (!vp) {
        vp = document.createElement('meta');
        vp.setAttribute('name', 'viewport');
        vp.setAttribute('content', 'width=device-width, initial-scale=1.0, user-scalable=yes');
        (document.head || document.documentElement).appendChild(vp);
      } else {
        var c = vp.getAttribute('content') || '';
        if (/width\s*=\s*\d+/i.test(c) || /user-scalable\s*=\s*(no|0)/i.test(c)) {
          vp.setAttribute('content', 'width=device-width, initial-scale=1.0, user-scalable=yes');
        }
      }
    }

    function ensureStyles() {
      if (document.getElementById('grow-chart-bridge-style')) return;
      var st = document.createElement('style');
      st.id = 'grow-chart-bridge-style';
      st.textContent = [
        'html,body{max-width:100vw !important;overflow-x:hidden !important;box-sizing:border-box !important;}',
        '.react-grid-layout,.dashboard-grid,[class*="widget"],[class*="card"]{max-width:100% !important;box-sizing:border-box !important;}',
        'table,.table,[class*="table-responsive"]{max-width:100% !important;}',
        '.grow-chart-btn{display:inline-flex;align-items:center;justify-content:center;margin-left:4px;width:18px;height:18px;padding:0;font-size:11px;line-height:1;font-weight:700;color:#00796B;background:#E0F2F1;border:1px solid #80CBC4;border-radius:4px;cursor:pointer;vertical-align:middle;flex-shrink:0;text-decoration:none;}',
        '.grow-chart-btn:active{opacity:0.75;}'
      ].join('');
      (document.head || document.documentElement).appendChild(st);
    }

    function hideFloatingZoomTvBar() {
      try {
        var nodes = document.querySelectorAll('div, aside, section, nav');
        for (var i = 0; i < nodes.length && i < 1500; i++) {
          var el = nodes[i];
          if (!el || el.getAttribute('data-grow-zoom-hidden') === '1') continue;
          var txt = (el.textContent || '').replace(/\s+/g, ' ').trim();
          if (!txt || txt.length > 36) continue;
          if (!/\b\d{2,3}%\b/.test(txt) || !/\bTV\b/.test(txt)) continue;
          var cs = window.getComputedStyle(el);
          if (cs && (cs.position === 'fixed' || cs.position === 'sticky')) {
            el.setAttribute('data-grow-zoom-hidden', '1');
            el.style.setProperty('display', 'none', 'important');
          }
        }
      } catch (e) {}
    }

    function createChartButton(sym) {
      var btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'grow-chart-btn';
      btn.setAttribute('data-grow-chart-btn', '1');
      btn.setAttribute('data-grow-symbol', sym);
      btn.setAttribute('title', 'Open ' + sym + ' in Grow Chart');
      btn.setAttribute('aria-label', 'Open ' + sym + ' in Grow Chart');
      btn.textContent = '\u2197';
      btn.addEventListener('click', function (ev) {
        ev.preventDefault();
        ev.stopPropagation();
        openNativeChart(sym);
      }, false);
      return btn;
    }

    function annotateTables() {
      ensureMobileViewport();
      ensureStyles();
      hideFloatingZoomTvBar();
      var links = document.querySelectorAll('table a[href], .table a[href], [role="table"] a[href], [class*="table"] a[href], [class*="grid"] a[href], [class*="widget"] a[href]');
      if (!links || links.length === 0) {
        links = document.querySelectorAll('a[href*="/stocks/"], a[href*="/stocks-new"], a[href*="/fundamentals/"]');
      }
      var added = 0;
      for (var i = 0; i < links.length && i < 2000; i++) {
        var a = links[i];
        if (!a || a.getAttribute('data-grow-patched') === '1') continue;
        if (a.closest && a.closest('nav, header, footer, .navbar, .dropdown-menu, [role="navigation"]')) continue;
        var sym = extractSymbolFromHref(a.getAttribute('href'));
        if (!sym) continue;
        var cell = a.closest ? a.closest('td, th, [role="cell"]') : null;
        if (cell && cell.querySelector('[data-grow-chart-btn="1"]')) {
          a.setAttribute('data-grow-patched', '1');
          continue;
        }
        var next = a.nextElementSibling;
        if (next && next.getAttribute && next.getAttribute('data-grow-chart-btn') === '1') {
          a.setAttribute('data-grow-patched', '1');
          continue;
        }
        a.setAttribute('data-grow-patched', '1');
        var btn = createChartButton(sym);
        if (a.parentNode) {
          a.parentNode.insertBefore(btn, a.nextSibling);
          added++;
        }
      }
      return added;
    }

    var HEADER_SKIP_RE = /^(SYMBOL|STOCK|NAME|SR|NO|S\.?NO|NAN|NULL|NA|LTP|PRICE|CHG|CHANGE|VOL|VOLUME|ACTION|CHART|D%|H%|VR|FS|TS|MS|RS|SS)$/i;

    function resolveWidgetTitle(tableEl, fallbackIdx) {
      try {
        var container = tableEl.closest
          ? tableEl.closest('.react-grid-item, [class*="widget"], .card, .panel, .dashboard-widget, section')
          : null;
        if (!container) container = tableEl.parentElement;
        if (container) {
          var head = container.querySelector(
            'h1, h2, h3, h4, h5, h6, .card-title, .card-header, .panel-title, [class*="widget-title"], [class*="widget-header"], [class*="header"] span, [class*="title"]'
          );
          if (head) {
            var ht = (head.textContent || '').replace(/\s+/g, ' ').trim();
            // Strip trailing timestamps like "30th Nov, 3:15pm candle @ 3:30pm"
            ht = ht.replace(/\b\d{1,2}(?:st|nd|rd|th)?\s+[A-Za-z]{3},?\s+\d{1,2}:\d{2}.*$/i, '').trim();
            if (ht.length >= 1 && ht.length <= 42) return ht;
          }
          var walkerText = (container.innerText || '').split(/\n+/);
          for (var i = 0; i < walkerText.length && i < 6; i++) {
            var line = walkerText[i].trim();
            if (!line || line.length > 42) continue;
            if (/candle|updated|refreshed|\d{1,2}:\d{2}|symbol\s+/i.test(line)) continue;
            if (HEADER_SKIP_RE.test(line)) continue;
            return line;
          }
        }
      } catch (e) {}
      return 'Widget ' + (fallbackIdx + 1);
    }

    function extractAtlasWidgets() {
      try {
        if (!window.GrowChartBridge || typeof window.GrowChartBridge.onAtlasStocksExtracted !== 'function') {
          return;
        }
        var tables = document.querySelectorAll('table, [role="table"]');
        if (!tables || tables.length === 0) return;
        if (!window.__growLastAtlasSnap) window.__growLastAtlasSnap = {};
        var nameCounts = {};
        for (var t = 0; t < tables.length && t < 30; t++) {
          var tbl = tables[t];
          if (!tbl) continue;
          var baseTitle = resolveWidgetTitle(tbl, t);
          var seenCount = (nameCounts[baseTitle] || 0) + 1;
          nameCounts[baseTitle] = seenCount;
          var widgetName = seenCount > 1 ? (baseTitle + ' (' + seenCount + ')') : baseTitle;

          var syms = [];
          var symSeen = {};
          var rows = tbl.querySelectorAll('tbody tr, tr');
          for (var r = 0; r < rows.length && r < 400; r++) {
            var row = rows[r];
            if (!row || (row.closest && row.closest('thead'))) continue;
            var sym = null;
            var link = row.querySelector('a[href*="/stocks/"], a[href*="/stocks-new"], a[href*="/fundamentals/"], a[href]');
            if (link) {
              sym = extractSymbolFromHref(link.getAttribute('href'));
              if (!sym) {
                var lt = (link.textContent || '').replace(/\u2197/g, '').trim();
                var cand = normalizeSymbol(lt);
                if (cand && !HEADER_SKIP_RE.test(cand)) sym = cand;
              }
            }
            if (!sym) {
              var firstCell = row.querySelector('td');
              if (firstCell) {
                var cloneTxt = (firstCell.textContent || '').replace(/\u2197/g, '').trim().split(/\s+/)[0] || '';
                var cand2 = normalizeSymbol(cloneTxt);
                if (cand2 && !HEADER_SKIP_RE.test(cand2) && !/^\d+$/.test(cand2)) sym = cand2;
              }
            }
            if (sym && !symSeen[sym]) {
              symSeen[sym] = true;
              syms.push(sym);
            }
          }

          if (syms.length > 0) {
            var serialized = JSON.stringify(syms);
            if (window.__growLastAtlasSnap[widgetName] !== serialized) {
              window.__growLastAtlasSnap[widgetName] = serialized;
              try {
                window.GrowChartBridge.onAtlasStocksExtracted(widgetName, serialized);
              } catch (bridgeErr) {}
            }
          }
        }
      } catch (e) {}
    }

    function parsePriceNum(txt) {
      if (!txt) return NaN;
      var s = String(txt).replace(/[\u20B9,\s]/g, '').replace(/Rs\.?/i, '');
      if (!s || s.indexOf('%') >= 0 || /^[+-]/.test(s)) return NaN;
      var m = s.match(/^(\d+(?:\.\d+)?)$/);
      if (!m) return NaN;
      var v = parseFloat(m[1]);
      return isFinite(v) && v > 0 ? v : NaN;
    }

    function parsePercentNum(txt) {
      if (!txt) return NaN;
      var s = String(txt).replace(/[,\s%]/g, '');
      var m = s.match(/^[+-]?\d+(?:\.\d+)?/);
      return m ? parseFloat(m[0]) : NaN;
    }

    function parseVolumeNum(txt) {
      if (!txt) return -1;
      var s = String(txt).replace(/[,\s]/g, '').toUpperCase();
      var m = s.match(/^(\d+(?:\.\d+)?)([KMLC]R?)?$/);
      if (!m) return -1;
      var n = parseFloat(m[1]);
      if (!isFinite(n) || n <= 0) return -1;
      var suf = m[2] || '';
      if (suf === 'K') n *= 1e3;
      else if (suf === 'L') n *= 1e5;
      else if (suf === 'M') n *= 1e6;
      else if (suf === 'CR' || suf === 'C') n *= 1e7;
      return Math.round(n);
    }

    function pushLiveTableTicks() {
      try {
        if (!window.AndroidBridge || typeof window.AndroidBridge.onLiveTick !== 'function') {
          return;
        }
        var tables = document.querySelectorAll('table, [role="table"]');
        if (!tables || tables.length === 0) return;
        if (!window.__growLastLiveTicks) window.__growLastLiveTicks = {};
        var changedTicks = [];

        for (var t = 0; t < tables.length && t < 30; t++) {
          var tbl = tables[t];
          if (!tbl) continue;
          var priceIdx = -1, chgIdx = -1, volIdx = -1;
          var headers = tbl.querySelectorAll('thead th, thead td, tr:first-child th');
          for (var h = 0; h < headers.length; h++) {
            var ht = (headers[h].textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
            // Always match %/change headers BEFORE price/close headers so "Close % chg" never maps to priceIdx
            if (/%|chg|change|\bpct\b|\bpercent\b/.test(ht)) {
              if (chgIdx < 0) chgIdx = h;
            } else if (volIdx < 0 && (/\b(vol|volume)\b/.test(ht))) {
              volIdx = h;
            } else if (priceIdx < 0 && (/\b(ltp|price|close|cmp|last)\b/.test(ht))) {
              priceIdx = h;
            }
          }

          var rows = tbl.querySelectorAll('tbody tr, tr');
          for (var r = 0; r < rows.length && r < 250 && changedTicks.length < 120; r++) {
            var row = rows[r];
            if (!row || (row.closest && row.closest('thead'))) continue;
            var sym = null;
            var link = row.querySelector('a[href*="/stocks/"], a[href*="/stocks-new"], a[href*="/fundamentals/"], a[href]');
            if (link) {
              sym = extractSymbolFromHref(link.getAttribute('href'));
              if (!sym) {
                var lt = (link.textContent || '').replace(/\u2197/g, '').trim();
                var cand = normalizeSymbol(lt);
                if (cand && !HEADER_SKIP_RE.test(cand)) sym = cand;
              }
            }
            if (!sym) {
              var firstCell = row.querySelector('td');
              if (firstCell) {
                var firstToken = (firstCell.textContent || '').replace(/\u2197/g, '').trim().split(/\s+/)[0] || '';
                var cand2 = normalizeSymbol(firstToken);
                if (cand2 && !HEADER_SKIP_RE.test(cand2) && !/^\d+$/.test(cand2)) sym = cand2;
              }
            }
            if (!sym) continue;

            var cells = row.querySelectorAll('td');
            var price = NaN, chg = NaN, vol = -1;
            if (priceIdx >= 0 && priceIdx < cells.length) {
              price = parsePriceNum(cells[priceIdx].textContent);
            }
            if (chgIdx >= 0 && chgIdx < cells.length) {
              chg = parsePercentNum(cells[chgIdx].textContent);
            }
            if (volIdx >= 0 && volIdx < cells.length) {
              vol = parseVolumeNum(cells[volIdx].textContent);
            }

            // Only extract unlabeled cells when unambiguously formatted (explicit currency for price, explicit % for change)
            if (!isFinite(chg)) {
              for (var c = 1; c < cells.length && c < 8; c++) {
                var cTxt = (cells[c].textContent || '').trim();
                if (!cTxt) continue;
                if (cTxt.indexOf('%') >= 0) {
                  chg = parsePercentNum(cTxt);
                  break;
                }
              }
            }
            if (!isFinite(price)) {
              for (var cp = 1; cp < cells.length && cp < 8; cp++) {
                var pTxt = (cells[cp].textContent || '').trim();
                if (!pTxt || pTxt.indexOf('%') >= 0) continue;
                if (/^(\u20B9|Rs\.?)/i.test(pTxt)) {
                  var pNum = parsePriceNum(pTxt);
                  if (isFinite(pNum) && pNum > 0 && pNum < 500000) {
                    price = pNum;
                    break;
                  }
                }
              }
            }

            // Final safeguard: never emit a price equal to |% change|
            if (isFinite(price) && isFinite(chg) && Math.abs(price - Math.abs(chg)) < 0.05) {
              price = NaN;
            }

            var sigKey = (isFinite(price) ? price.toFixed(2) : 'NA') + '|' +
              (isFinite(chg) ? chg.toFixed(2) : 'NA') + '|' + (vol > 0 ? String(vol) : 'NA');
            if (window.__growLastLiveTicks[sym] !== sigKey) {
              window.__growLastLiveTicks[sym] = sigKey;
              var item = { symbol: sym };
              if (isFinite(price) && price > 0) item.price = price;
              if (isFinite(chg)) item.changePct = chg;
              if (vol > 0) item.volume = vol;
              changedTicks.push(item);
            }
          }
        }

        if (changedTicks.length > 0) {
          try {
            window.AndroidBridge.onLiveTick(JSON.stringify(changedTicks));
          } catch (tickErr) {}
        }
      } catch (e) {}
    }

    if (!window.__growClickDelegated) {
      window.__growClickDelegated = true;
      document.addEventListener('click', function (ev) {
        if (!window.__growInterceptClicks) return;
        var target = ev.target;
        if (!target || !target.closest) return;
        if (target.closest('[data-grow-chart-btn="1"]')) return;
        var a = target.closest('a[href]');
        if (!a) return;
        if (a.closest('nav, header, footer, .navbar, .dropdown-menu, [role="navigation"]')) return;
        var sym = extractSymbolFromHref(a.getAttribute('href'));
        if (!sym) return;
        ev.preventDefault();
        ev.stopPropagation();
        openNativeChart(sym);
      }, true);
    }

    annotateTables();
    extractAtlasWidgets();
    pushLiveTableTicks();

    if (!window.__growBridgeObserver && document.body) {
      var timer = null;
      var tickTimer = null;
      var obs = new MutationObserver(function () {
        if (!tickTimer) {
          tickTimer = setTimeout(function () {
            tickTimer = null;
            try { pushLiveTableTicks(); } catch (e) {}
          }, 35);
        }
        if (timer) clearTimeout(timer);
        timer = setTimeout(function () {
          try { annotateTables(); } catch (e) {}
          try { extractAtlasWidgets(); } catch (e) {}
        }, 160);
      });
      obs.observe(document.body, { childList: true, subtree: true, characterData: true });
      window.__growBridgeObserver = obs;
    }
    return 'OK';
  } catch (e) {
    return 'ERR:' + String(e);
  }
})(__INTERCEPT__)
"""

    fun refreshStart(force: Boolean): String = REFRESH_TEMPLATE.replace("__FORCE__", if (force) "true" else "false")
    fun poll(): String = POLL
    fun timestamps(): String = TIMESTAMPS
    fun growBridgeScript(interceptLinks: Boolean): String =
        GROW_BRIDGE_TEMPLATE.replace("__INTERCEPT__", if (interceptLinks) "true" else "false")
    fun setInterceptLinksScript(interceptLinks: Boolean): String =
        "(function(){ if (window.location.protocol === 'https:' && /(^|\\.)chartink\\.com$/i.test(window.location.hostname || '')) { window.__growInterceptClicks = ${if (interceptLinks) "true" else "false"}; } })();"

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
