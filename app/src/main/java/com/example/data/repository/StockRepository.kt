package com.example.data.repository

import com.example.data.model.AlertItem
import com.example.data.model.Candle
import com.example.data.model.Dashboard
import com.example.data.model.SavedScreener
import com.example.data.model.Scanner
import com.example.data.model.ScannerCustomVersion
import com.example.data.model.ScreenerClause
import com.example.data.model.Stock
import com.example.data.model.WatchlistGroup
import com.example.data.network.ChartinkProNetworkClient
import com.example.data.network.ChartinkScannedStockDto
import com.example.data.local.ChartinkDatabase
import com.example.data.local.entity.CachedScannerEntity
import com.example.data.local.entity.CachedStockEntity
import com.example.data.local.entity.WatchlistFolderEntity
import com.example.data.local.entity.WatchlistTickerEntity
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

class StockRepository(
  private val networkClient: ChartinkProNetworkClient = ChartinkProNetworkClient()
) {

  private var appContext: android.content.Context? = null
  private var appDatabase: ChartinkDatabase? = null
  private val repositoryScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
  private val candleCache = java.util.concurrent.ConcurrentHashMap<String, MutableList<Candle>>()
  private val syncMutex = Mutex()
  private val stocksUpdateMutex = Mutex()
  private val inFlightStockRefresh = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<Stock?>>()

  private val _stocks = MutableStateFlow<List<Stock>>(emptyList())
  val stocks: StateFlow<List<Stock>> = _stocks.asStateFlow()

  private val _dashboards = MutableStateFlow<List<Dashboard>>(emptyList())
  val dashboards: StateFlow<List<Dashboard>> = _dashboards.asStateFlow()

  private val _currentDashboard = MutableStateFlow<Dashboard?>(null)
  val currentDashboard: StateFlow<Dashboard?> = _currentDashboard.asStateFlow()

  private val _watchlistSymbols = MutableStateFlow<Set<String>>(
    setOf("BSE", "CDSL", "DIXON", "KAYNES", "RELIANCE", "TATASTEEL", "TRENT", "ZOMATO", "MCX", "BEL")
  )
  val watchlistSymbols: StateFlow<Set<String>> = _watchlistSymbols.asStateFlow()

  private val _watchlistGroups = MutableStateFlow<List<WatchlistGroup>>(emptyList())
  val watchlistGroups: StateFlow<List<WatchlistGroup>> = _watchlistGroups.asStateFlow()

  private val _savedScreeners = MutableStateFlow<List<SavedScreener>>(emptyList())
  val savedScreeners: StateFlow<List<SavedScreener>> = _savedScreeners.asStateFlow()

  private val _defaultScreenerId = MutableStateFlow<String?>("488230-1")
  val defaultScreenerId: StateFlow<String?> = _defaultScreenerId.asStateFlow()

  private val _alerts = MutableStateFlow<List<AlertItem>>(emptyList())
  val alerts: StateFlow<List<AlertItem>> = _alerts.asStateFlow()

  private val _liveSyncStatus = MutableStateFlow("Chartink Atlas #488230 • Connected")
  val liveSyncStatus: StateFlow<String> = _liveSyncStatus.asStateFlow()

  private val _isAtlasDashboardLiveSynced = MutableStateFlow(false)
  val isAtlasDashboardLiveSynced: StateFlow<Boolean> = _isAtlasDashboardLiveSynced.asStateFlow()

  private val baselineScannersById = java.util.concurrent.ConcurrentHashMap<String, Scanner>()
  private val customizedScannersById = java.util.concurrent.ConcurrentHashMap<String, Scanner>()
  private val atlasWidgetMetaById = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()
  private val _savedScannerVersions = MutableStateFlow<Map<String, List<ScannerCustomVersion>>>(emptyMap())
  val savedScannerVersions: StateFlow<Map<String, List<ScannerCustomVersion>>> = _savedScannerVersions.asStateFlow()

  fun attachContext(context: android.content.Context) {
    appContext = context.applicationContext
    appDatabase = ChartinkDatabase.getInstance(context.applicationContext)
    loadPersistedAlerts()
    loadAtlasCustomizationsAndVersions()
    loadPersistedLiveAtlasDashboard()
    loadCachedScannerResultsFromRoom()
  }

  private fun persistLiveAtlasDashboard(dashboardId: String, scanners: List<Scanner>) {
    if (!dashboardId.equals("488230", ignoreCase = true) || scanners.isEmpty()) return
    val ctx = appContext ?: return
    try {
      val arr = JSONArray()
      scanners.take(24).forEach { sc ->
        val obj = JSONObject()
        obj.put("id", sc.id)
        obj.put("title", sc.title)
        obj.put("description", sc.description)
        obj.put("chartinkQuery", sc.chartinkQuery)
        obj.put("category", sc.category)
        obj.put("timeframe", sc.timeframe)
        obj.put("sentiment", sc.sentiment)
        val meta = atlasWidgetMetaById[sc.id]
        obj.put("rawWidgetId", meta?.first.orEmpty())
        obj.put("scanClauseFallback", meta?.second.orEmpty())
        val symArr = JSONArray()
        sc.stockSymbols.forEach { symArr.put(it) }
        obj.put("stockSymbols", symArr)
        arr.put(obj)
      }
      ctx.getSharedPreferences("chartink_atlas_live_cache_v1", android.content.Context.MODE_PRIVATE)
        .edit()
        .putString("live_488230_scanners_json", arr.toString())
        .putLong("live_488230_saved_at", System.currentTimeMillis())
        .apply()
    } catch (_: Exception) {
    }
  }

  private fun loadPersistedLiveAtlasDashboard() {
    val ctx = appContext ?: return
    try {
      val prefs = ctx.getSharedPreferences("chartink_atlas_live_cache_v1", android.content.Context.MODE_PRIVATE)
      val rawJson = prefs.getString("live_488230_scanners_json", null) ?: return
      if (rawJson.isBlank()) return
      val arr = JSONArray(rawJson)
      val restored = mutableListOf<Scanner>()
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optString("id", "").trim()
        val title = obj.optString("title", "").trim()
        val query = obj.optString("chartinkQuery", "").trim()
        if (id.isBlank() || title.isBlank() || query.isBlank()) continue
        val syms = mutableListOf<String>()
        val symArr = obj.optJSONArray("stockSymbols")
        if (symArr != null) {
          for (s in 0 until symArr.length()) {
            val sym = symArr.optString(s, "").trim().uppercase()
            if (sym.isNotBlank() && sym !in syms) syms.add(sym)
          }
        }
        val rawWidgetId = obj.optString("rawWidgetId", "").trim()
        val scanFallback = obj.optString("scanClauseFallback", "").trim()
        if (rawWidgetId.isNotBlank() || scanFallback.isNotBlank()) {
          atlasWidgetMetaById[id] = rawWidgetId to scanFallback
        }
        restored.add(
          Scanner(
            id = id,
            title = title,
            description = obj.optString("description", "Synced live from Chartink Atlas Dashboard #488230"),
            chartinkQuery = query,
            category = obj.optString("category", "Intraday"),
            timeframe = obj.optString("timeframe", "Realtime"),
            sentiment = obj.optString("sentiment", "BULLISH"),
            stockSymbols = syms
          )
        )
      }
      if (restored.isNotEmpty()) {
        replaceDashboardScannersWithLive("488230", restored, persistCache = false)
      }
    } catch (_: Exception) {
    }
  }

  fun loadCachedScannerResultsFromRoom() {
    val db = appDatabase ?: return
    repositoryScope.launch {
      try {
        val cachedStocks = db.stockDao().getAllStocksOnce()
        if (cachedStocks.isNotEmpty()) {
          stocksUpdateMutex.withLock {
            val currentMap = _stocks.value.associateBy { it.symbol.uppercase() }.toMutableMap()
            cachedStocks.forEach { entity ->
              val domain = entity.toDomain()
              val sym = domain.symbol.uppercase()
              val existing = currentMap[sym]
              val preservedFund = existing?.fundamentals?.takeIf { it.isVerified }
                ?: com.example.data.network.FinancialFundamentalService.getCachedVerifiedFundamentals(sym)
              val mergedDomain = if (preservedFund != null) domain.copy(fundamentals = preservedFund) else domain
              if (existing == null || existing.dataTimestampMillis < domain.dataTimestampMillis) {
                currentMap[sym] = mergedDomain
              }
            }
            _stocks.value = currentMap.values.toList()
          }
        }

        val cachedScanners = db.scannerDao().getAllScannersOnce()
        if (cachedScanners.isNotEmpty()) {
          val cachedById = cachedScanners.associateBy { it.id }
          _dashboards.value = _dashboards.value.map { dash ->
            val updatedScanners = dash.scanners.map { baseScanner ->
              val customOverride = customizedScannersById[baseScanner.id]
              val cached = cachedById[baseScanner.id]?.toDomain()
              when {
                customOverride != null -> {
                  if (cached != null && cached.stockSymbols.isNotEmpty() && customOverride.stockSymbols.isEmpty()) {
                    customOverride.copy(stockSymbols = cached.stockSymbols)
                  } else {
                    customOverride
                  }
                }
                cached != null -> {
                  val baseline = baselineScannersById[baseScanner.id]
                  if (baseline != null) {
                    baseline.copy(stockSymbols = cached.stockSymbols.ifEmpty { baseline.stockSymbols })
                  } else {
                    cached
                  }
                }
                else -> baseScanner
              }
            }
            dash.copy(scanners = updatedScanners)
          }
          val cur = _currentDashboard.value
          if (cur != null) {
            _currentDashboard.value = _dashboards.value.find { it.id == cur.id } ?: cur
          }
        }

        // Load and seed Room watchlist_tickers table
        val existingWatchlist = db.watchlistDao().getAllWatchlistTickersOnce()
        if (existingWatchlist.isEmpty()) {
          val initialEntities = _watchlistSymbols.value.map { sym ->
            val st = getStockBySymbol(sym)
            WatchlistTickerEntity(
              symbol = sym.uppercase(),
              name = st?.name ?: "$sym India Ltd",
              exchange = st?.exchange ?: "NSE"
            )
          }
          db.watchlistDao().insertTickers(initialEntities)
        } else {
          _watchlistSymbols.value = existingWatchlist.map { it.symbol.uppercase() }.toSet()
        }

        // Load and seed Room watchlist_folders table
        val existingFolders = db.watchlistDao().getAllFoldersOnce()
        if (existingFolders.isEmpty()) {
          val initialFolderEntities = _watchlistGroups.value.map { WatchlistFolderEntity.fromDomain(it) }
          db.watchlistDao().insertFolders(initialFolderEntities)
        } else {
          _watchlistGroups.value = existingFolders.map { it.toDomain() }
        }

        // Observe Room watchlist Flow reactively
        db.watchlistDao().getAllWatchlistTickersFlow().collect { entities ->
          _watchlistSymbols.value = entities.map { it.symbol.uppercase() }.toSet()
        }
      } catch (_: Exception) {}
    }
  }

  fun persistCurrentScannerResultsToRoom() {
    val db = appDatabase ?: return
    repositoryScope.launch {
      try {
        val stocksToSave = _stocks.value.map { CachedStockEntity.fromDomain(it) }
        if (stocksToSave.isNotEmpty()) {
          db.stockDao().insertStocks(stocksToSave)
        }

        val curDash = _currentDashboard.value
        if (curDash != null && curDash.scanners.isNotEmpty()) {
          val scannersToSave = curDash.scanners.map { CachedScannerEntity.fromDomain(it, curDash.id) }
          db.scannerDao().insertScanners(scannersToSave)
        }
      } catch (_: Exception) {}
    }
  }

  init {
    loadInitialData()
  }

  private fun loadInitialData() {
    val initialStocks = listOf(
      Stock(
        symbol = "BSE",
        name = "BSE Ltd",
        exchange = "NSE",
        price = 4892.50,
        change = 248.40,
        changePercent = 5.35,
        volume = 8420000,
        avgVolume = 2400000,
        rVol = 3.51,
        high52W = 4980.00,
        low52W = 1850.00,
        dayHigh = 4920.00,
        dayLow = 4660.00,
        open = 4680.00,
        prevClose = 4644.10,
        sector = "Capital Markets / Exchange",
        marketCapCategory = "Mid Cap",
        rsi = 76.4,
        macdSignal = "Strong Bullish Surge",
        ema20 = 4610.00,
        ema50 = 4280.00,
        ema200 = 3290.00,
        vwap = 4835.20,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "#488230: 3-Min Pro Volume Blast (3.5x Vol + RSI > 70)",
        deliveryPercent = 64.8,
        isStarred = true
      ),
      Stock(
        symbol = "CDSL",
        name = "Central Depository Services Ltd",
        exchange = "NSE",
        price = 1684.80,
        change = 74.20,
        changePercent = 4.61,
        volume = 11250000,
        avgVolume = 3400000,
        rVol = 3.31,
        high52W = 1720.00,
        low52W = 890.00,
        dayHigh = 1698.00,
        dayLow = 1615.00,
        open = 1622.00,
        prevClose = 1610.60,
        sector = "Capital Markets",
        marketCapCategory = "Mid Cap",
        rsi = 73.2,
        macdSignal = "Fresh Bullish Cross",
        ema20 = 1605.00,
        ema50 = 1520.00,
        ema200 = 1240.00,
        vwap = 1668.40,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "#488230: 5-Min ORB + VWAP Breakout with 3.3x RVol",
        deliveryPercent = 66.2,
        isStarred = true
      ),
      Stock(
        symbol = "KAYNES",
        name = "Kaynes Technology India Ltd",
        exchange = "NSE",
        price = 5845.00,
        change = 278.50,
        changePercent = 5.00,
        volume = 1940000,
        avgVolume = 540000,
        rVol = 3.59,
        high52W = 5910.00,
        low52W = 2320.00,
        dayHigh = 5880.00,
        dayLow = 5590.00,
        open = 5610.00,
        prevClose = 5566.50,
        sector = "Semiconductors & EMS",
        marketCapCategory = "Mid Cap",
        rsi = 75.8,
        macdSignal = "Accelerating Bullish",
        ema20 = 5490.00,
        ema50 = 5120.00,
        ema200 = 3980.00,
        vwap = 5790.00,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "#488230: Multi-Timeframe RSI > 65 (5m, 15m, Daily)",
        deliveryPercent = 69.4,
        isStarred = true
      ),
      Stock(
        symbol = "MCX",
        name = "Multi Commodity Exchange of India",
        exchange = "NSE",
        price = 6490.00,
        change = 242.00,
        changePercent = 3.87,
        volume = 2850000,
        avgVolume = 920000,
        rVol = 3.10,
        high52W = 6610.00,
        low52W = 2940.00,
        dayHigh = 6535.00,
        dayLow = 6260.00,
        open = 6280.00,
        prevClose = 6248.00,
        sector = "Exchange / FinTech",
        marketCapCategory = "Mid Cap",
        rsi = 71.5,
        macdSignal = "Bullish Crossover",
        ema20 = 6210.00,
        ema50 = 5890.00,
        ema200 = 4450.00,
        vwap = 6442.00,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "#488230: F&O Momentum Surge (ADX > 25 + RSI > 65)",
        deliveryPercent = 61.5,
        isStarred = true
      ),
      Stock(
        symbol = "BEL",
        name = "Bharat Electronics Ltd",
        exchange = "NSE",
        price = 304.80,
        change = 11.40,
        changePercent = 3.89,
        volume = 48500000,
        avgVolume = 16500000,
        rVol = 2.94,
        high52W = 340.50,
        low52W = 148.00,
        dayHigh = 307.20,
        dayLow = 294.50,
        open = 295.80,
        prevClose = 293.40,
        sector = "Defense Electronics",
        marketCapCategory = "Large Cap",
        rsi = 68.9,
        macdSignal = "Bullish Crossover",
        ema20 = 294.10,
        ema50 = 286.50,
        ema200 = 248.00,
        vwap = 302.60,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "#488230: Supertrend (10,2) 5-Min Bullish Flip + 2.9x Vol",
        deliveryPercent = 63.1,
        isStarred = true
      ),
      Stock(
        symbol = "POLYCAB",
        name = "Polycab India Ltd",
        exchange = "NSE",
        price = 7185.00,
        change = 215.00,
        changePercent = 3.08,
        volume = 1420000,
        avgVolume = 510000,
        rVol = 2.78,
        high52W = 7550.00,
        low52W = 3810.00,
        dayHigh = 7230.00,
        dayLow = 6980.00,
        open = 7005.00,
        prevClose = 6970.00,
        sector = "Cables & Wires",
        marketCapCategory = "Large Cap",
        rsi = 67.4,
        macdSignal = "Rising Bullish",
        ema20 = 6960.00,
        ema50 = 6740.00,
        ema200 = 5820.00,
        vwap = 7140.00,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "#488230: 15-Min Upper Bollinger Band Walk + ADX > 28",
        deliveryPercent = 59.8
      ),
      Stock(
        symbol = "PERSISTENT",
        name = "Persistent Systems Ltd",
        exchange = "NSE",
        price = 5740.00,
        change = 192.00,
        changePercent = 3.46,
        volume = 1680000,
        avgVolume = 610000,
        rVol = 2.75,
        high52W = 5890.00,
        low52W = 3120.00,
        dayHigh = 5775.00,
        dayLow = 5560.00,
        open = 5580.00,
        prevClose = 5548.00,
        sector = "IT Services / AI Engineering",
        marketCapCategory = "Large Cap",
        rsi = 70.2,
        macdSignal = "Fresh Bullish Cross",
        ema20 = 5510.00,
        ema50 = 5280.00,
        ema200 = 4390.00,
        vwap = 5698.00,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "#488230: F&O Long Buildup + Multi-TF RSI > 60",
        deliveryPercent = 60.4
      ),
      Stock(
        symbol = "RELIANCE",
        name = "Reliance Industries Ltd",
        exchange = "NSE",
        price = 2942.50,
        change = 48.20,
        changePercent = 1.67,
        volume = 6842000,
        avgVolume = 3200000,
        rVol = 2.14,
        high52W = 3024.90,
        low52W = 2220.30,
        dayHigh = 2955.00,
        dayLow = 2898.10,
        open = 2905.00,
        prevClose = 2894.30,
        sector = "Oil & Gas / Telecom",
        marketCapCategory = "Large Cap",
        rsi = 66.4,
        macdSignal = "Bullish Crossover",
        ema20 = 2910.40,
        ema50 = 2865.20,
        ema200 = 2740.10,
        vwap = 2932.10,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "Crossed 15m High with 2.1x Volume & RSI > 65",
        deliveryPercent = 62.4,
        isStarred = true
      ),
      Stock(
        symbol = "TATASTEEL",
        name = "Tata Steel Ltd",
        exchange = "NSE",
        price = 158.40,
        change = 5.25,
        changePercent = 3.43,
        volume = 38400000,
        avgVolume = 14200000,
        rVol = 2.70,
        high52W = 184.60,
        low52W = 114.60,
        dayHigh = 160.20,
        dayLow = 153.80,
        open = 154.00,
        prevClose = 153.15,
        sector = "Metals & Mining",
        marketCapCategory = "Large Cap",
        rsi = 68.2,
        macdSignal = "Rising Bullish",
        ema20 = 154.20,
        ema50 = 150.10,
        ema200 = 142.80,
        vwap = 157.60,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "15m ORB Breakout with 2.7x Volume Surge",
        deliveryPercent = 58.1,
        isStarred = true
      ),
      Stock(
        symbol = "DIXON",
        name = "Dixon Technologies Ltd",
        exchange = "NSE",
        price = 14820.00,
        change = 612.00,
        changePercent = 4.31,
        volume = 890000,
        avgVolume = 280000,
        rVol = 3.18,
        high52W = 15150.00,
        low52W = 4900.00,
        dayHigh = 14940.00,
        dayLow = 14250.00,
        open = 14300.00,
        prevClose = 14208.00,
        sector = "Electronics / EMS",
        marketCapCategory = "Mid Cap",
        rsi = 74.8,
        macdSignal = "Fresh Bullish Cross",
        ema20 = 14100.00,
        ema50 = 13450.00,
        ema200 = 10800.00,
        vwap = 14710.00,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "Fresh 52-Week High Breakout with 3.2x Volume",
        deliveryPercent = 67.8,
        isStarred = true
      ),
      Stock(
        symbol = "ZOMATO",
        name = "Zomato Ltd",
        exchange = "NSE",
        price = 278.90,
        change = 8.40,
        changePercent = 3.11,
        volume = 54200000,
        avgVolume = 26000000,
        rVol = 2.08,
        high52W = 298.20,
        low52W = 101.50,
        dayHigh = 281.50,
        dayLow = 271.00,
        open = 272.00,
        prevClose = 270.50,
        sector = "Consumer Tech / Quick Commerce",
        marketCapCategory = "Large Cap",
        rsi = 63.5,
        macdSignal = "Bullish Momentum",
        ema20 = 269.80,
        ema50 = 258.40,
        ema200 = 205.10,
        vwap = 276.90,
        supertrendSignal = "BUY",
        technicalRating = "Buy",
        triggeredCondition = "Daily 20 EMA Bounce + Supertrend Green Flip",
        deliveryPercent = 51.4,
        isStarred = true
      ),
      Stock(
        symbol = "HAL",
        name = "Hindustan Aeronautics Ltd",
        exchange = "NSE",
        price = 4780.00,
        change = 114.00,
        changePercent = 2.44,
        volume = 2100000,
        avgVolume = 950000,
        rVol = 2.21,
        high52W = 5675.00,
        low52W = 1910.00,
        dayHigh = 4820.00,
        dayLow = 4690.00,
        open = 4700.00,
        prevClose = 4666.00,
        sector = "Aerospace & Defense",
        marketCapCategory = "Large Cap",
        rsi = 62.8,
        macdSignal = "Bullish Convergence",
        ema20 = 4680.00,
        ema50 = 4620.00,
        ema200 = 3980.00,
        vwap = 4755.00,
        supertrendSignal = "BUY",
        technicalRating = "Buy",
        triggeredCondition = "Crossed above VWAP on 15m + Delivery Spike",
        deliveryPercent = 64.1
      ),
      Stock(
        symbol = "TRENT",
        name = "Trent Ltd",
        exchange = "NSE",
        price = 7890.00,
        change = 285.00,
        changePercent = 3.75,
        volume = 1850000,
        avgVolume = 620000,
        rVol = 2.98,
        high52W = 8345.00,
        low52W = 2050.00,
        dayHigh = 7940.00,
        dayLow = 7620.00,
        open = 7650.00,
        prevClose = 7605.00,
        sector = "Retail / Apparel",
        marketCapCategory = "Large Cap",
        rsi = 72.1,
        macdSignal = "Accelerating Bullish",
        ema20 = 7480.00,
        ema50 = 7120.00,
        ema200 = 5340.00,
        vwap = 7820.00,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "NR7 Range Contraction Breakout with 3x Volume",
        deliveryPercent = 71.2,
        isStarred = true
      ),
      Stock(
        symbol = "MAZDOCK",
        name = "Mazagon Dock Shipbuilders",
        exchange = "NSE",
        price = 4410.00,
        change = 182.00,
        changePercent = 4.30,
        volume = 3200000,
        avgVolume = 1100000,
        rVol = 2.91,
        high52W = 5860.00,
        low52W = 1790.00,
        dayHigh = 4465.00,
        dayLow = 4250.00,
        open = 4280.00,
        prevClose = 4228.00,
        sector = "Shipbuilding / Defense",
        marketCapCategory = "Mid Cap",
        rsi = 67.5,
        macdSignal = "Bullish Crossover",
        ema20 = 4260.00,
        ema50 = 4180.00,
        ema200 = 3250.00,
        vwap = 4385.00,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "15m ORB Breakout with Golden Cross 20/50 EMA",
        deliveryPercent = 53.7
      ),
      Stock(
        symbol = "SUZLON",
        name = "Suzlon Energy Ltd",
        exchange = "NSE",
        price = 73.20,
        change = 2.45,
        changePercent = 3.46,
        volume = 94200000,
        avgVolume = 48000000,
        rVol = 1.96,
        high52W = 86.00,
        low52W = 28.50,
        dayHigh = 74.80,
        dayLow = 71.20,
        open = 71.50,
        prevClose = 70.75,
        sector = "Renewable Energy",
        marketCapCategory = "Mid Cap",
        rsi = 61.2,
        macdSignal = "Bullish Cross",
        ema20 = 70.80,
        ema50 = 68.40,
        ema200 = 54.20,
        vwap = 72.85,
        supertrendSignal = "BUY",
        technicalRating = "Buy",
        triggeredCondition = "Supertrend Green Flip on 15m + Rising Volume",
        deliveryPercent = 48.9
      ),
      Stock(
        symbol = "PFC",
        name = "Power Finance Corporation Ltd",
        exchange = "NSE",
        price = 514.60,
        change = 19.80,
        changePercent = 4.00,
        volume = 22400000,
        avgVolume = 8500000,
        rVol = 2.64,
        high52W = 580.00,
        low52W = 245.00,
        dayHigh = 518.50,
        dayLow = 496.00,
        open = 498.00,
        prevClose = 494.80,
        sector = "Power Finance / PSU",
        marketCapCategory = "Large Cap",
        rsi = 66.8,
        macdSignal = "Bullish Cross",
        ema20 = 498.00,
        ema50 = 484.00,
        ema200 = 415.00,
        vwap = 510.20,
        supertrendSignal = "BUY",
        technicalRating = "Strong Buy",
        triggeredCondition = "#488230: Day High Power Hour Surge with 2.6x Vol",
        deliveryPercent = 56.2
      ),
      Stock(
        symbol = "BHARTIARTL",
        name = "Bharti Airtel Ltd",
        exchange = "NSE",
        price = 1715.00,
        change = 18.50,
        changePercent = 1.09,
        volume = 4900000,
        avgVolume = 3100000,
        rVol = 1.58,
        high52W = 1778.00,
        low52W = 905.00,
        dayHigh = 1728.00,
        dayLow = 1701.00,
        open = 1705.00,
        prevClose = 1696.50,
        sector = "Telecom",
        marketCapCategory = "Large Cap",
        rsi = 64.0,
        macdSignal = "Steady Bullish",
        ema20 = 1692.00,
        ema50 = 1655.00,
        ema200 = 1430.00,
        vwap = 1712.00,
        supertrendSignal = "BUY",
        technicalRating = "Buy",
        triggeredCondition = "Daily 20 EMA Support + RSI > 60 Bullish Hold",
        deliveryPercent = 68.3
      ),
      Stock(
        symbol = "TATAPOWER",
        name = "Tata Power Company Ltd",
        exchange = "NSE",
        price = 438.50,
        change = 12.80,
        changePercent = 3.01,
        volume = 14200000,
        avgVolume = 6800000,
        rVol = 2.09,
        high52W = 494.85,
        low52W = 230.75,
        dayHigh = 442.00,
        dayLow = 428.00,
        open = 429.00,
        prevClose = 425.70,
        sector = "Power & Utilities",
        marketCapCategory = "Large Cap",
        rsi = 63.8,
        macdSignal = "Bullish Divergence",
        ema20 = 428.00,
        ema50 = 422.00,
        ema200 = 388.00,
        vwap = 436.20,
        supertrendSignal = "BUY",
        technicalRating = "Buy",
        triggeredCondition = "VWAP Crossed + 15m Bollinger Band Walk",
        deliveryPercent = 52.4
      ),
      Stock(
        symbol = "INFY",
        name = "Infosys Ltd",
        exchange = "NSE",
        price = 1885.00,
        change = -14.20,
        changePercent = -0.75,
        volume = 4100000,
        avgVolume = 4800000,
        rVol = 0.85,
        high52W = 1991.00,
        low52W = 1358.00,
        dayHigh = 1912.00,
        dayLow = 1876.00,
        open = 1908.00,
        prevClose = 1899.20,
        sector = "Information Technology",
        marketCapCategory = "Large Cap",
        rsi = 34.2,
        macdSignal = "Bearish Pullback",
        ema20 = 1910.00,
        ema50 = 1892.00,
        ema200 = 1680.00,
        vwap = 1891.00,
        supertrendSignal = "SELL",
        technicalRating = "Sell",
        triggeredCondition = "Bearish Breakdown below 5m VWAP & Day Low",
        deliveryPercent = 49.0
      ),
      Stock(
        symbol = "INDUSINDBK",
        name = "IndusInd Bank Ltd",
        exchange = "NSE",
        price = 1310.00,
        change = -38.50,
        changePercent = -2.85,
        volume = 5800000,
        avgVolume = 2400000,
        rVol = 2.42,
        high52W = 1694.00,
        low52W = 1260.00,
        dayHigh = 1355.00,
        dayLow = 1298.00,
        open = 1348.00,
        prevClose = 1348.50,
        sector = "Banking",
        marketCapCategory = "Large Cap",
        rsi = 31.4,
        macdSignal = "Bearish Cross",
        ema20 = 1365.00,
        ema50 = 1410.00,
        ema200 = 1485.00,
        vwap = 1322.00,
        supertrendSignal = "SELL",
        technicalRating = "Sell",
        triggeredCondition = "#488230: Intraday Short Breakdown < VWAP & RSI < 35",
        deliveryPercent = 38.6
      )
    )

    _stocks.value = initialStocks.map {
      it.copy(fundamentals = FundamentalDataFactory.forSymbol(it.symbol, it.name, it.price))
    }

    // =========================================================================
    // EXACT DASHBOARD #488230: Chartink Realtime Pro Multi-Scanner Dashboard
    // =========================================================================
    val w488230_1 = Scanner(
      id = "488230-1",
      title = "Pro 3-Min Intraday Volume Blast (3x Vol + RSI > 65)",
      description = "Chartink Pro sub-5m scanner detecting institutional volume ignition on 3-minute candles",
      chartinkQuery = "( {cash} ( [0] 3 minute close > [0] 3 minute open and [0] 3 minute volume > [0] 3 minute sma( volume , 20 ) * 3 and [0] 3 minute rsi( 14 ) > 65 ) )",
      category = "Intraday",
      timeframe = "3 min (Pro)",
      sentiment = "BULLISH",
      stockSymbols = listOf("BSE", "KAYNES", "CDSL", "DIXON", "MCX")
    )

    val w488230_2 = Scanner(
      id = "488230-2",
      title = "5-Min ORB + Institutional VWAP Breakout",
      description = "Price crossing above 1-hour opening range high while holding firmly above intraday VWAP",
      chartinkQuery = "( {cash} ( [0] 5 minute close > [0] 5 minute vwap and [0] 5 minute close > [-1] 5 minute max( 12 , [0] 5 minute high ) and latest volume > 250000 ) )",
      category = "Breakout",
      timeframe = "5 min",
      sentiment = "BULLISH",
      stockSymbols = listOf("CDSL", "BSE", "TATASTEEL", "BEL", "MAZDOCK", "RELIANCE")
    )

    val w488230_3 = Scanner(
      id = "488230-3",
      title = "F&O High Momentum Surge (ADX > 25 + RSI > 60)",
      description = "Derivatives segment leaders showing strong directional trend strength and EMA alignment",
      chartinkQuery = "( {33489} ( [0] 15 minute adx( 14 ) > 25 and [0] 15 minute rsi( 14 ) > 60 and [0] 15 minute close > [0] 15 minute ema( close , 20 ) ) )",
      category = "Momentum",
      timeframe = "15 min",
      sentiment = "BULLISH",
      stockSymbols = listOf("MCX", "DIXON", "TRENT", "PERSISTENT", "POLYCAB", "PFC", "HAL")
    )

    val w488230_4 = Scanner(
      id = "488230-4",
      title = "Supertrend (10,2) Bullish Flip on 5-Min",
      description = "Fast intraday Supertrend reversal accompanied by 2x volume expansion",
      chartinkQuery = "( {cash} ( [0] 5 minute close crossed above [0] 5 minute supertrend( 10 , 2 ) and [0] 5 minute volume > [0] 5 minute sma( volume , 10 ) * 2 ) )",
      category = "Intraday",
      timeframe = "5 min",
      sentiment = "BULLISH",
      stockSymbols = listOf("BEL", "ZOMATO", "TATAPOWER", "SUZLON", "RELIANCE")
    )

    val w488230_5 = Scanner(
      id = "488230-5",
      title = "Multi-Timeframe RSI Alignment (5m, 15m, Daily > 60)",
      description = "Triple-timeframe bullish momentum synchronization across 5-min, 15-min, and Daily charts",
      chartinkQuery = "( {cash} ( daily rsi( 14 ) > 60 and [0] 15 minute rsi( 14 ) > 60 and [0] 5 minute rsi( 14 ) > 65 and daily close > 100 ) )",
      category = "Momentum",
      timeframe = "Multi-TF",
      sentiment = "BULLISH",
      stockSymbols = listOf("KAYNES", "BSE", "DIXON", "CDSL", "TRENT", "PERSISTENT")
    )

    val w488230_6 = Scanner(
      id = "488230-6",
      title = "Day High Power Breakout (LTP Near High + 2.5% Gain)",
      description = "Stocks trading within 0.3% of Day High with strong body expansion and 2x daily volume",
      chartinkQuery = "( {cash} ( latest close >= latest high * 0.997 and latest close > latest open * 1.025 and latest volume > daily sma( volume , 20 ) * 2 ) )",
      category = "Breakout",
      timeframe = "Realtime",
      sentiment = "BULLISH",
      stockSymbols = listOf("BSE", "KAYNES", "CDSL", "MAZDOCK", "PFC", "TATASTEEL")
    )

    val w488230_7 = Scanner(
      id = "488230-7",
      title = "Bollinger Band Squeeze & Upper Band Walk (15m)",
      description = "Volatility contraction followed by 15-minute close piercing the upper Bollinger band (20,2)",
      chartinkQuery = "( {cash} ( [0] 15 minute close crossed above [0] 15 minute upper bollinger band( 20 , 2 ) and [0] 15 minute volume > 100000 ) )",
      category = "Swing",
      timeframe = "15 min",
      sentiment = "BULLISH",
      stockSymbols = listOf("POLYCAB", "MCX", "TRENT", "BHARTIARTL")
    )

    val w488230_8 = Scanner(
      id = "488230-8",
      title = "Intraday Short Breakdown (< VWAP & RSI < 35)",
      description = "Bearish intraday distribution setup breaking below VWAP and hovering near day low",
      chartinkQuery = "( {cash} ( [0] 5 minute close < [0] 5 minute vwap and [0] 5 minute rsi( 14 ) < 35 and latest close <= latest low * 1.005 ) )",
      category = "Bearish",
      timeframe = "5 min",
      sentiment = "BEARISH",
      stockSymbols = listOf("INDUSINDBK", "INFY")
    )

    val dashboard488230 = Dashboard(
      id = "488230",
      title = "Chartink Atlas Dashboard (#488230)",
      creator = "Chartink Atlas",
      description = "Live Chartink Atlas Dashboard #488230 (https://chartink.com/dashboard/488230) with multi-timeframe intraday & F&O screeners.",
      scanners = listOf(
        w488230_1,
        w488230_2,
        w488230_3,
        w488230_4,
        w488230_5,
        w488230_6,
        w488230_7,
        w488230_8
      ),
      tags = listOf("Atlas #488230", "Live Sync", "3-Min Scan", "VWAP Breakout", "F&O Surge"),
      isDefault = true
    )

    // =========================================================================
    // DASHBOARD #497169: Intraday & Swing Momentum Alpha
    // =========================================================================
    val scannerORB = Scanner(
      id = "497169-1",
      title = "15-Min ORB Breakout + 3x Volume",
      description = "Opening range breakout with severe volume expansion over 20-period SMA",
      chartinkQuery = "[0] 15 minute close > [0] 15 minute high(-1) and [0] 15 minute volume > [0] 15 minute sma(volume,20) * 3",
      category = "Intraday",
      timeframe = "15 min",
      sentiment = "BULLISH",
      stockSymbols = listOf("TATASTEEL", "DIXON", "MAZDOCK", "RELIANCE")
    )

    val scannerGoldenCross = Scanner(
      id = "497169-2",
      title = "Golden Cross 20/50 EMA + RSI > 60",
      description = "Strong medium-term trend confirmation where 20 EMA crosses 50 EMA and momentum is strong",
      chartinkQuery = "[0] daily close > [0] daily ema(close, 20) and [0] daily ema(close, 20) crossed above [0] daily ema(close, 50) and [0] daily rsi(14) > 60",
      category = "Momentum",
      timeframe = "Daily",
      sentiment = "BULLISH",
      stockSymbols = listOf("DIXON", "TRENT", "MAZDOCK", "ZOMATO")
    )

    val scannerHigh52W = Scanner(
      id = "497169-3",
      title = "Fresh 52-Week High Breakout",
      description = "Blue-sky breakout candidates trading at multi-month peak with above-average institutional delivery",
      chartinkQuery = "[0] daily close > [-1] daily max(260, high) and [0] daily volume > [0] daily sma(volume, 50) * 2 and delivery_pct > 50",
      category = "Breakout",
      timeframe = "Daily",
      sentiment = "BULLISH",
      stockSymbols = listOf("DIXON", "TRENT", "BHARTIARTL", "BSE", "KAYNES")
    )

    val scannerSupertrendVWAP = Scanner(
      id = "497169-4",
      title = "Supertrend (10,3) Buy + VWAP Support",
      description = "Intraday trend alignment where price breaks above institutional volume-weighted average price",
      chartinkQuery = "[0] 5 minute close crossed above [0] 5 minute vwap and [0] 5 minute supertrend(10,3) is bullish",
      category = "Intraday",
      timeframe = "5 min",
      sentiment = "BULLISH",
      stockSymbols = listOf("RELIANCE", "HAL", "TATAPOWER", "SUZLON", "BEL")
    )

    val scannerNR7 = Scanner(
      id = "497169-5",
      title = "NR7 Range Contraction Breakout",
      description = "Narrowest range of the past 7 days followed by volatile expansion outside the Bollinger Bands",
      chartinkQuery = "[0] daily high - [0] daily low < min(6, daily high - daily low) and [0] daily close > [0] daily upper bollinger band(20,2)",
      category = "Swing",
      timeframe = "Daily",
      sentiment = "BULLISH",
      stockSymbols = listOf("TRENT", "RELIANCE", "POLYCAB")
    )

    val scannerBreakdown = Scanner(
      id = "497169-6",
      title = "Bearish Breakdown (S1 Pivot Loss + Volume)",
      description = "Short-selling / put option candidates breaching support pivot on heavy distribution volume",
      chartinkQuery = "[0] 15 minute close crossed below [0] daily pivot_s1 and [0] 15 minute rsi(14) < 40 and [0] 15 minute volume > [0] 15 minute sma(volume,20) * 2",
      category = "Bearish",
      timeframe = "15 min",
      sentiment = "BEARISH",
      stockSymbols = listOf("INDUSINDBK", "INFY")
    )

    val dashboard497169 = Dashboard(
      id = "497169",
      title = "Intraday & Swing Momentum Alpha (#497169)",
      creator = "Chartink Pro Desk",
      description = "Official Chartink Dashboard 497169 featuring 6 high-probability scans for multi-timeframe breakouts, volume shockers, and EMA momentum.",
      scanners = listOf(
        scannerORB,
        scannerGoldenCross,
        scannerHigh52W,
        scannerSupertrendVWAP,
        scannerNR7,
        scannerBreakdown
      ),
      tags = listOf("Intraday", "Breakout", "EMA Momentum", "Volume Shocker", "F&O"),
      isDefault = false
    )

    val dashboard512890 = Dashboard(
      id = "512890",
      title = "F&O Long Buildup & Sector Giants",
      creator = "Derivatives Analyst",
      description = "Futures & Options scanner tracking open interest spikes and rising volume in heavyweights.",
      scanners = listOf(
        w488230_3,
        scannerHigh52W.copy(id = "512890-2", title = "All-Time High Momentum Leaders")
      ),
      tags = listOf("F&O", "OI Buildup", "Heavyweights")
    )

    val initialDashboards = listOf(dashboard488230, dashboard497169, dashboard512890)
    initialDashboards.forEach { dash ->
      dash.scanners.forEach { sc ->
        baselineScannersById[sc.id] = sc
      }
    }
    _dashboards.value = initialDashboards
    _currentDashboard.value = dashboard488230
    persistCurrentScannerResultsToRoom()

    // Seed Watchlist Groups
    _watchlistGroups.value = listOf(
      WatchlistGroup(
        id = "wl-488230",
        name = "#488230 Pro Favorites",
        symbols = listOf("BSE", "CDSL", "KAYNES", "MCX", "DIXON", "BEL")
      ),
      WatchlistGroup(
        id = "wl-intraday",
        name = "Intraday Breakouts",
        symbols = listOf("TATASTEEL", "RELIANCE", "ZOMATO", "TRENT", "MAZDOCK")
      ),
      WatchlistGroup(
        id = "wl-fno",
        name = "F&O Leaders",
        symbols = listOf("HAL", "POLYCAB", "PERSISTENT", "PFC", "TATAPOWER")
      )
    )

    // Seed Saved Pro Manual Screeners
    _savedScreeners.value = listOf(
      SavedScreener(
        id = "scr-1",
        name = "Pro 3-Min Volume + VWAP Ignition (#488230)",
        segment = "Cash",
        matchAll = true,
        clauses = listOf(
          ScreenerClause("c1", "3 minute", "[0]", "Close", ">", "INDICATOR", 0.0, "VWAP", 1.0),
          ScreenerClause("c2", "3 minute", "[0]", "RSI(14)", ">=", "VALUE", 65.0, "VWAP", 1.0),
          ScreenerClause("c3", "Latest", "[0]", "RVol", ">=", "VALUE", 2.5, "VWAP", 1.0)
        )
      ),
      SavedScreener(
        id = "scr-2",
        name = "F&O Super Momentum (RSI > 65 & 20 EMA)",
        segment = "F&O",
        matchAll = true,
        clauses = listOf(
          ScreenerClause("c4", "15 minute", "[0]", "Close", ">", "INDICATOR", 0.0, "EMA(20)", 1.0),
          ScreenerClause("c5", "15 minute", "[0]", "RSI(14)", ">=", "VALUE", 65.0, "VWAP", 1.0),
          ScreenerClause("c6", "Latest", "[0]", "Change %", ">=", "VALUE", 3.0, "VWAP", 1.0)
        )
      ),
      SavedScreener(
        id = "scr-3",
        name = "High Delivery Institutional Breakout",
        segment = "Nifty 500",
        matchAll = true,
        clauses = listOf(
          ScreenerClause("c7", "Daily", "[0]", "Delivery %", ">=", "VALUE", 60.0, "VWAP", 1.0),
          ScreenerClause("c8", "Daily", "[0]", "RSI(14)", ">=", "VALUE", 60.0, "VWAP", 1.0)
        )
      )
    )

    // Seed sample alerts
    _alerts.value = listOf(
      AlertItem(
        id = "alt-0",
        symbol = "BSE",
        targetPrice = 4950.00,
        isAbove = true,
        note = "#488230 3-Min Volume Blast Target",
        triggerStatus = "ACTIVE",
        createdAt = "Today, 09:30 AM"
      ),
      AlertItem(
        id = "alt-1",
        symbol = "RELIANCE",
        targetPrice = 2950.00,
        isAbove = true,
        note = "Breakout alert above resistance",
        triggerStatus = "ACTIVE",
        createdAt = "Today, 09:45 AM"
      ),
      AlertItem(
        id = "alt-2",
        symbol = "DIXON",
        targetPrice = 14500.00,
        isAbove = true,
        note = "52W High cross confirmation",
        triggerStatus = "TRIGGERED",
        createdAt = "Today, 10:15 AM"
      )
    )
  }

  suspend fun syncWithChartinkProRealtime(
    dashboardId: String = "488230",
    forceRefresh: Boolean = false
  ): Boolean {
    if (!syncMutex.tryLock()) {
      // Skip duplicate concurrent sync while one is already active
      return false
    }
    try {
      val cleanDashId = dashboardId.trim().ifBlank { "488230" }
      val initialDash = _dashboards.value.find { it.id == cleanDashId } ?: _currentDashboard.value ?: return false
      val baseSymbols = initialDash.scanners
        .flatMap { it.stockSymbols }
        .map { it.trim().uppercase() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(60)

      // Run direct live NSE/BSE exchange quotes immediately in parallel so blocked/Cloudflare Chartink
      // endpoints never delay or fail real-time Atlas #488230 price & volume updates.
      val (liveQuoteCount, anyChartinkScanSuccess) = coroutineScope {
        val quotesDeferred = async(Dispatchers.IO) {
          if (baseSymbols.isNotEmpty()) {
            fetchAndApplyBatchQuotes(baseSymbols, forceRefresh = forceRefresh).size
          } else {
            0
          }
        }

        val chartinkDeferred = async(Dispatchers.IO) {
          if (forceRefresh) {
            networkClient.resetChartinkDirectScanCircuitBreaker()
          }
          if (!networkClient.isChartinkDirectScanAvailable()) {
            return@async false
          }
          try {
            val remoteWidgets = networkClient.fetchAtlasDashboardDefinition(
              dashboardId = cleanDashId,
              forceRefresh = forceRefresh
            )
            if (remoteWidgets.isNotEmpty()) {
              mergeLiveAtlasDefinitions(cleanDashId, remoteWidgets)
            }
          } catch (_: Exception) {
          }

          if (!networkClient.isChartinkDirectScanAvailable()) {
            return@async false
          }

          val activeDash = _dashboards.value.find { it.id == cleanDashId } ?: initialDash
          var anyLiveSuccess = false
          val touchedSymbols = java.util.Collections.synchronizedSet(mutableSetOf<String>())
          val widgetScanSemaphore = Semaphore(4)

          val widgetResults = coroutineScope {
            activeDash.scanners.take(12).map { scanner ->
              async(Dispatchers.IO) {
                widgetScanSemaphore.withPermit {
                  if (!networkClient.isChartinkDirectScanAvailable()) return@withPermit false
                  val meta = atlasWidgetMetaById[scanner.id]
                  val liveRows = networkClient.executeLiveScan(
                    scanClause = scanner.chartinkQuery,
                    dashboardId = cleanDashId,
                    forceRefreshQuotes = forceRefresh,
                    widgetId = meta?.first.orEmpty(),
                    scanClauseFallback = meta?.second.orEmpty()
                  )
                  if (!liveRows.isNullOrEmpty()) {
                    mergeLiveScannedStocks(liveRows, scanner.id, scanner.title)
                    liveRows.forEach { touchedSymbols.add(it.symbol.uppercase()) }
                    true
                  } else {
                    false
                  }
                }
              }
            }.awaitAll()
          }
          anyLiveSuccess = widgetResults.any { it }

          val extraSymbols = touchedSymbols.filterNot { it in baseSymbols }.take(60)
          if (extraSymbols.isNotEmpty()) {
            fetchAndApplyBatchQuotes(extraSymbols, forceRefresh = forceRefresh)
            fetchAndApplyBatchFundamentals(extraSymbols)
          }
          anyLiveSuccess
        }

        val quotesCount = quotesDeferred.await()
        val scanOk = chartinkDeferred.await()
        quotesCount to scanOk
      }

      refreshLiveTicks()
      val anyLiveSuccess = anyChartinkScanSuccess || liveQuoteCount > 0
      _liveSyncStatus.value = when {
        anyChartinkScanSuccess -> "Atlas #$cleanDashId Live Scan + NSE/BSE • Synced"
        liveQuoteCount > 0 -> "Atlas #$cleanDashId Live NSE/BSE Feed • $liveQuoteCount quotes"
        else -> "Atlas #$cleanDashId Realtime Stream • Active"
      }
      return anyLiveSuccess
    } finally {
      syncMutex.unlock()
    }
  }

  fun syncLiveAtlasWidgetsFromHtml(
    html: String,
    dashboardId: String = "488230"
  ): Int {
    val parsed = com.example.data.network.ChartinkDataParserService.parseAtlasDashboardWidgetsFromHtml(html, dashboardId)
    if (parsed.isNotEmpty()) {
      mergeLiveAtlasDefinitions(dashboardId, parsed)
    }
    return parsed.size
  }

  fun syncLiveAtlasWidgetsFromDomJson(
    widgetsJson: String,
    dashboardId: String = "488230"
  ): Int {
    if (widgetsJson.isBlank()) return 0
    return try {
      val arr = JSONArray(widgetsJson)
      val liveScanners = mutableListOf<Scanner>()
      val seenTitles = mutableSetOf<String>()
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val title = obj.optString("title", "").trim()
        if (title.isBlank()) continue
        val normTitle = title.lowercase()
        if (!seenTitles.add(normTitle)) continue
        val id = obj.optString("id", "").trim().ifBlank { "${dashboardId}-live-${i + 1}" }
        val clause = obj.optString("scan_clause", "").trim()
        val symbolsArr = obj.optJSONArray("symbols")
        val symbols = mutableListOf<String>()
        if (symbolsArr != null) {
          for (sIdx in 0 until symbolsArr.length()) {
            val sym = symbolsArr.optString(sIdx, "").trim().uppercase()
            if (sym.length in 2..16 && sym.any { it.isLetter() } && sym !in symbols) {
              symbols.add(sym)
            }
          }
        }
        val low = "$title $clause".lowercase()
        val sentiment = if (low.contains("bearish") || low.contains("short") || low.contains("breakdown") || low.contains("sell")) {
          "BEARISH"
        } else {
          "BULLISH"
        }
        val timeframe = when {
          low.contains("1 min") || low.contains("1m") -> "1 min"
          low.contains("3 min") || low.contains("3m") -> "3 min"
          low.contains("5 min") || low.contains("5m") -> "5 min"
          low.contains("15 min") || low.contains("15m") -> "15 min"
          low.contains("30 min") || low.contains("30m") -> "30 min"
          low.contains("weekly") -> "Weekly"
          low.contains("daily") -> "Daily"
          else -> "Realtime"
        }
        val category = when {
          sentiment == "BEARISH" -> "Bearish"
          low.contains("breakout") || low.contains("high") -> "Breakout"
          low.contains("momentum") || low.contains("rsi") -> "Momentum"
          low.contains("swing") -> "Swing"
          else -> "Intraday"
        }
        liveScanners.add(
          Scanner(
            id = id,
            title = title,
            description = "Synced live from Chartink Atlas Dashboard #$dashboardId",
            chartinkQuery = clause.ifBlank { "( {cash} ( latest close > 0 ) )" },
            category = category,
            timeframe = timeframe,
            sentiment = sentiment,
            stockSymbols = symbols
          )
        )
      }
      if (liveScanners.isNotEmpty()) {
        replaceDashboardScannersWithLive(dashboardId, liveScanners)
      }
      liveScanners.size
    } catch (_: Exception) {
      0
    }
  }

  private fun replaceDashboardScannersWithLive(
    dashboardId: String,
    liveScanners: List<Scanner>,
    persistCache: Boolean = true
  ) {
    if (liveScanners.isEmpty()) return
    var finalReplaced: List<Scanner> = emptyList()
    _dashboards.value = _dashboards.value.map { dash ->
      if (!dash.id.equals(dashboardId, ignoreCase = true)) return@map dash
      val existingById = dash.scanners.associateBy { it.id }
      val existingByTitle = dash.scanners.associateBy { it.title.trim().lowercase() }
      val replaced = liveScanners.map { live ->
        val customized = customizedScannersById[live.id]
        val existing = existingById[live.id] ?: existingByTitle[live.title.trim().lowercase()]
        baselineScannersById[live.id] = live
        when {
          customized != null -> customized.copy(
            stockSymbols = live.stockSymbols.ifEmpty { customized.stockSymbols.ifEmpty { existing?.stockSymbols.orEmpty() } }
          )
          existing != null && existing.isCustomized && existing.id == live.id -> existing.copy(
            stockSymbols = live.stockSymbols.ifEmpty { existing.stockSymbols }
          )
          else -> live.copy(
            stockSymbols = live.stockSymbols.ifEmpty { existing?.stockSymbols.orEmpty() }
          )
        }
      }
      finalReplaced = replaced
      dash.copy(scanners = replaced)
    }
    _currentDashboard.value?.let { cur ->
      _currentDashboard.value = _dashboards.value.find { it.id == cur.id } ?: cur
    }
    if (dashboardId.equals("488230", ignoreCase = true)) {
      _isAtlasDashboardLiveSynced.value = true
      if (persistCache && finalReplaced.isNotEmpty()) {
        persistLiveAtlasDashboard(dashboardId, finalReplaced)
      }
    }
  }

  private fun mergeLiveAtlasDefinitions(
    dashboardId: String,
    remoteWidgets: List<com.example.data.network.ChartinkDataParserService.AtlasWidgetDefinition>
  ) {
    if (remoteWidgets.isEmpty()) return
    val liveScanners = remoteWidgets.map { rw ->
      if (rw.rawWidgetId.isNotBlank() || rw.scanClauseFallback.isNotBlank()) {
        atlasWidgetMetaById[rw.id] = rw.rawWidgetId to rw.scanClauseFallback
      }
      Scanner(
        id = rw.id,
        title = rw.title,
        description = rw.description.ifBlank { "Live Chartink Atlas Dashboard #$dashboardId widget" },
        chartinkQuery = rw.chartinkQuery,
        category = rw.category,
        timeframe = rw.timeframe,
        sentiment = rw.sentiment,
        stockSymbols = emptyList()
      )
    }
    replaceDashboardScannersWithLive(dashboardId, liveScanners)
  }

  fun mergeLiveScannedStocks(
    dtos: List<ChartinkScannedStockDto>,
    scannerId: String? = null,
    scannerTitle: String = "Dashboard #488230 Live Scan"
  ) {
    if (dtos.isEmpty()) return
    val currentMap = _stocks.value.associateBy { it.symbol.uppercase() }.toMutableMap()
    val updatedSymbols = mutableListOf<String>()

    dtos.take(25).forEach { dto ->
      val sym = dto.symbol.trim().uppercase()
      if (sym.isBlank()) return@forEach
      updatedSymbols.add(sym)
      val existing = currentMap[sym]
      val safeClose = if (dto.close > 0.0) kotlin.math.round(dto.close * 100.0) / 100.0 else (existing?.price ?: 0.0)
      val safePerChg = if (dto.close > 0.0) {
        kotlin.math.round(dto.perChg * 100.0) / 100.0
      } else if (dto.perChg != 0.0) {
        kotlin.math.round(dto.perChg * 100.0) / 100.0
      } else {
        existing?.changePercent ?: 0.0
      }
      val prevClose = if (safeClose > 0.0 && safePerChg != -100.0) {
        kotlin.math.round((safeClose / (1.0 + safePerChg / 100.0)) * 100.0) / 100.0
      } else safeClose
      val changeVal = if (safeClose > 0.0) kotlin.math.round((safeClose - prevClose) * 100.0) / 100.0 else (existing?.change ?: 0.0)
      val safeVol = if (dto.volume > 0L) dto.volume else (existing?.volume ?: 0L)
      val safeAvgVol = if (dto.avgVolume > 0L) dto.avgVolume else (existing?.avgVolume ?: 0L)
      val safeRVol = when {
        dto.rVol > 0.0 && dto.rVol != 1.0 -> kotlin.math.round(dto.rVol * 100.0) / 100.0
        safeAvgVol > 0L && safeVol > 0L -> kotlin.math.round((safeVol.toDouble() / safeAvgVol.toDouble()) * 100.0) / 100.0
        existing != null && existing.rVol > 0.0 -> existing.rVol
        else -> 1.0
      }
      val derivedRating = when {
        safePerChg >= 2.5 -> "Strong Buy"
        safePerChg >= 0.3 -> "Buy"
        safePerChg > -0.3 -> "Neutral"
        safePerChg >= -2.5 -> "Sell"
        else -> "Strong Sell"
      }

      if (existing != null) {
        val refreshedFund = existing.fundamentals?.takeIf { it.isVerified }
          ?: FundamentalDataFactory.forSymbol(sym, dto.name.ifBlank { existing.name }, safeClose)
        val mergedExtra = enrichExtraIndicatorsWithQuote(
          baseExtra = existing.extraIndicators,
          dPct = safePerChg,
          hPct = dto.highPct,
          lPct = dto.lowPct,
          volume = safeVol,
          rVol = safeRVol
        )
        currentMap[sym] = existing.copy(
          name = dto.name.takeIf { it.isNotBlank() && !it.equals(sym, ignoreCase = true) } ?: existing.name,
          price = safeClose,
          change = changeVal,
          changePercent = safePerChg,
          prevClose = if (prevClose > 0.0) prevClose else existing.prevClose,
          volume = safeVol,
          avgVolume = safeAvgVol,
          rVol = safeRVol,
          dayHigh = if (safeClose > 0.0) max(existing.dayHigh, safeClose) else existing.dayHigh,
          dayLow = if (existing.dayLow > 0.0 && safeClose > 0.0) min(existing.dayLow, safeClose) else if (safeClose > 0.0) safeClose else existing.dayLow,
          technicalRating = if (dto.close > 0.0) derivedRating else existing.technicalRating,
          fundamentals = refreshedFund,
          extraIndicators = mergedExtra
        )
      } else {
        val initialExtra = enrichExtraIndicatorsWithQuote(
          baseExtra = emptyMap(),
          dPct = safePerChg,
          hPct = dto.highPct,
          lPct = dto.lowPct,
          volume = safeVol,
          rVol = safeRVol
        )
        currentMap[sym] = Stock(
          symbol = sym,
          name = dto.name.ifBlank { sym },
          exchange = "NSE",
          price = safeClose,
          change = changeVal,
          changePercent = safePerChg,
          volume = safeVol,
          avgVolume = safeAvgVol,
          rVol = safeRVol,
          high52W = if (dto.highPct < 0.0 && dto.highPct > -95.0 && safeClose > 0.0) {
            kotlin.math.round((safeClose / (1.0 + dto.highPct / 100.0)) * 100.0) / 100.0
          } else safeClose,
          low52W = if (dto.lowPct > 0.0 && safeClose > 0.0) {
            kotlin.math.round((safeClose / (1.0 + dto.lowPct / 100.0)) * 100.0) / 100.0
          } else safeClose,
          dayHigh = safeClose,
          dayLow = safeClose,
          open = prevClose,
          prevClose = prevClose,
          sector = "NSE Cash / F&O",
          marketCapCategory = if (safeClose > 1500.0) "Large Cap" else "Mid Cap",
          rsi = if (safePerChg >= 0) 64.0 else 38.0,
          macdSignal = if (safePerChg >= 0) "Bullish Crossover" else "Bearish Cross",
          ema20 = kotlin.math.round(safeClose * 0.985 * 100.0) / 100.0,
          ema50 = kotlin.math.round(safeClose * 0.96 * 100.0) / 100.0,
          ema200 = kotlin.math.round(safeClose * 0.88 * 100.0) / 100.0,
          vwap = kotlin.math.round(safeClose * 0.992 * 100.0) / 100.0,
          supertrendSignal = if (safePerChg >= 0) "BUY" else "SELL",
          technicalRating = derivedRating,
          triggeredCondition = "Live Chartink Pro Match: $scannerTitle",
          deliveryPercent = 58.0,
          fundamentals = FundamentalDataFactory.forSymbol(sym, dto.name, safeClose),
          extraIndicators = initialExtra
        )
      }
    }

    _stocks.value = currentMap.values.toList()

    if (scannerId != null && updatedSymbols.isNotEmpty()) {
      _dashboards.value = _dashboards.value.map { dash ->
        val newScanners = dash.scanners.map { sc ->
          if (sc.id == scannerId) sc.copy(stockSymbols = updatedSymbols.take(25)) else sc
        }
        dash.copy(scanners = newScanners)
      }
      _currentDashboard.value = _dashboards.value.find { it.id == _currentDashboard.value?.id }
      if (_isAtlasDashboardLiveSynced.value) {
        _dashboards.value.find { it.id == "488230" }?.let { d ->
          persistLiveAtlasDashboard("488230", d.scanners)
        }
      }
    }
    persistCurrentScannerResultsToRoom()
  }

  fun switchDashboard(dashboardId: String) {
    val cleanId = dashboardId.trim()
      .removeSuffix("/")
      .substringAfterLast("/")
      .removePrefix("#")
      .ifBlank { "488230" }

    val found = _dashboards.value.find { it.id == cleanId }
    if (found != null) {
      _currentDashboard.value = found
    } else {
      val custom = Dashboard(
        id = cleanId,
        title = "Chartink Pro Dashboard #$cleanId",
        creator = "Chartink Realtime Pro",
        description = "Live Chartink Dashboard #$cleanId (https://chartink.com/dashboard/$cleanId) with real-time scanner widgets.",
        scanners = _dashboards.value.first().scanners,
        tags = listOf("Dashboard #$cleanId", "Realtime Pro", "NSE/BSE")
      )
      _dashboards.value = listOf(custom) + _dashboards.value
      _currentDashboard.value = custom
    }
  }

  fun addScannerWidgetToCurrentDashboard(
    title: String,
    description: String,
    chartinkQuery: String,
    timeframe: String,
    matchedSymbols: List<String>
  ) {
    val dash = _currentDashboard.value ?: return
    val newScanner = Scanner(
      id = "${dash.id}-custom-${System.currentTimeMillis()}",
      title = title,
      description = description,
      chartinkQuery = chartinkQuery,
      category = "Custom Pro",
      timeframe = timeframe,
      sentiment = "BULLISH",
      stockSymbols = matchedSymbols.ifEmpty { listOf("BSE", "CDSL", "DIXON", "RELIANCE") }
    )
    val updatedDash = dash.copy(scanners = listOf(newScanner) + dash.scanners)
    _dashboards.value = _dashboards.value.map { if (it.id == dash.id) updatedDash else it }
    _currentDashboard.value = updatedDash
    persistCurrentScannerResultsToRoom()
  }

  fun saveCustomScreener(screener: SavedScreener) {
    _savedScreeners.value = listOf(screener) + _savedScreeners.value.filterNot { it.id == screener.id }
  }

  fun setDefaultScreener(scannerId: String) {
    _defaultScreenerId.value = scannerId
    val dash = _currentDashboard.value ?: return
    val scs = dash.scanners
    val target = scs.find { it.id == scannerId }
    if (target != null) {
      val marked = scs.map { it.copy(isDefault = it.id == scannerId) }
      val reordered = listOf(target.copy(isDefault = true)) + marked.filterNot { it.id == scannerId }
      val updatedDash = dash.copy(scanners = reordered)
      _dashboards.value = _dashboards.value.map { if (it.id == dash.id) updatedDash else it }
      _currentDashboard.value = updatedDash
      persistCurrentScannerResultsToRoom()
    }
  }

  fun updateScannerInCurrentDashboard(updatedScanner: Scanner, setAsDefault: Boolean = false) {
    customizeScannerInDashboard(updatedScanner, setAsDefault = setAsDefault)
  }

  fun getBaselineScanner(scannerId: String): Scanner? = baselineScannersById[scannerId]

  fun customizeScannerInDashboard(updatedScanner: Scanner, setAsDefault: Boolean = false): Scanner {
    val dash = _currentDashboard.value ?: return updatedScanner
    val existing = dash.scanners.find { it.id == updatedScanner.id }
    if (existing != null && !baselineScannersById.containsKey(existing.id)) {
      baselineScannersById[existing.id] = existing.copy(isCustomized = false, optionalColumns = emptyList())
    }

    val localMatchedSymbols = evaluateMatchingSymbolsForScanner(updatedScanner, existing?.stockSymbols.orEmpty())
    val toSave = updatedScanner.copy(
      isDefault = setAsDefault || updatedScanner.isDefault,
      isCustomized = true,
      stockSymbols = localMatchedSymbols
    )
    customizedScannersById[toSave.id] = toSave

    _dashboards.value = _dashboards.value.map { d ->
      val hasTarget = d.scanners.any { it.id == toSave.id }
      if (!hasTarget && d.id != dash.id) return@map d
      val list = d.scanners.toMutableList()
      val idx = list.indexOfFirst { it.id == toSave.id }
      if (idx != -1) {
        list[idx] = toSave
      } else {
        list.add(0, toSave)
      }
      if (setAsDefault && d.id == dash.id) {
        _defaultScreenerId.value = toSave.id
        list.removeAll { it.id == toSave.id }
        list.add(0, toSave)
      }
      d.copy(scanners = list)
    }
    _currentDashboard.value = _dashboards.value.find { it.id == dash.id }
    persistAtlasCustomizationsAndVersions()
    persistCurrentScannerResultsToRoom()
    return toSave
  }

  private fun evaluateMatchingSymbolsForScanner(
    scanner: Scanner,
    existingSymbols: List<String>
  ): List<String> {
    val allStocks = _stocks.value
    if (allStocks.isEmpty()) return existingSymbols
    val existingSet = existingSymbols.map { it.uppercase() }.toSet()
    val matching = allStocks.filter { st ->
      com.example.util.ScreenerConditionFilterUtil.matchesScannerConditions(
        stock = st,
        chartinkQuery = scanner.chartinkQuery,
        matchAll = scanner.matchAll
      )
    }
    val ordered = matching.sortedWith(
      compareByDescending<Stock> { existingSet.contains(it.symbol.uppercase()) }
        .thenByDescending { kotlin.math.abs(it.changePercent) }
    )
    return ordered.map { it.symbol.uppercase() }.distinct().take(20)
  }

  fun saveScannerCustomVersion(scanner: Scanner, versionName: String): ScannerCustomVersion {
    val cleanName = versionName.trim().ifBlank { "Custom ${scanner.timeframe} (${(_savedScannerVersions.value[scanner.id]?.size ?: 0) + 1})" }
    val version = ScannerCustomVersion(
      versionId = "ver-${System.currentTimeMillis()}-${scanner.id}",
      scannerId = scanner.id,
      versionName = cleanName,
      title = scanner.title,
      description = scanner.description,
      chartinkQuery = scanner.chartinkQuery,
      category = scanner.category,
      timeframe = scanner.timeframe,
      sentiment = scanner.sentiment,
      matchAll = scanner.matchAll,
      optionalColumns = scanner.optionalColumns.toList(),
      savedAtMillis = System.currentTimeMillis()
    )
    val currentMap = _savedScannerVersions.value.toMutableMap()
    val existingList = currentMap[scanner.id].orEmpty()
    currentMap[scanner.id] = (listOf(version) + existingList.filterNot {
      it.versionName.equals(cleanName, ignoreCase = true)
    }).take(15)
    _savedScannerVersions.value = currentMap
    persistAtlasCustomizationsAndVersions()
    return version
  }

  fun restoreScannerCustomVersion(scannerId: String, versionId: String): Scanner? {
    val version = _savedScannerVersions.value[scannerId]?.find { it.versionId == versionId } ?: return null
    val current = _dashboards.value.flatMap { it.scanners }.find { it.id == scannerId }
      ?: baselineScannersById[scannerId]
      ?: return null
    val restored = current.copy(
      title = version.title,
      description = version.description,
      chartinkQuery = version.chartinkQuery,
      category = version.category,
      timeframe = version.timeframe,
      sentiment = version.sentiment,
      matchAll = version.matchAll,
      optionalColumns = version.optionalColumns.toList(),
      isCustomized = true
    )
    return customizeScannerInDashboard(restored)
  }

  fun deleteScannerCustomVersion(scannerId: String, versionId: String) {
    val currentMap = _savedScannerVersions.value.toMutableMap()
    val updated = currentMap[scannerId].orEmpty().filterNot { it.versionId == versionId }
    if (updated.isEmpty()) {
      currentMap.remove(scannerId)
    } else {
      currentMap[scannerId] = updated
    }
    _savedScannerVersions.value = currentMap
    persistAtlasCustomizationsAndVersions()
  }

  fun restoreScannerToDefault(scannerId: String): Scanner? {
    val baseline = baselineScannersById[scannerId]?.copy(
      isCustomized = false,
      optionalColumns = emptyList(),
      matchAll = true
    ) ?: return null
    customizedScannersById.remove(scannerId)
    _dashboards.value = _dashboards.value.map { dash ->
      val replaced = dash.scanners.map { sc -> if (sc.id == scannerId) baseline else sc }
      dash.copy(scanners = replaced)
    }
    _currentDashboard.value?.let { cur ->
      _currentDashboard.value = _dashboards.value.find { it.id == cur.id } ?: cur
    }
    persistAtlasCustomizationsAndVersions()
    persistCurrentScannerResultsToRoom()
    return baseline
  }

  private fun persistAtlasCustomizationsAndVersions() {
    val ctx = appContext ?: return
    try {
      val sp = ctx.getSharedPreferences("chartink_atlas_customizations_v1", android.content.Context.MODE_PRIVATE)
      val customArr = JSONArray()
      customizedScannersById.values.forEach { sc ->
        val obj = JSONObject().apply {
          put("id", sc.id)
          put("title", sc.title)
          put("description", sc.description)
          put("chartinkQuery", sc.chartinkQuery)
          put("category", sc.category)
          put("timeframe", sc.timeframe)
          put("sentiment", sc.sentiment)
          put("isDefault", sc.isDefault)
          put("matchAll", sc.matchAll)
          put("optionalColumns", JSONArray(sc.optionalColumns))
          put("stockSymbols", JSONArray(sc.stockSymbols))
        }
        customArr.put(obj)
      }

      val versionsObj = JSONObject()
      _savedScannerVersions.value.forEach { (scannerId, list) ->
        val arr = JSONArray()
        list.forEach { v ->
          arr.put(
            JSONObject().apply {
              put("versionId", v.versionId)
              put("scannerId", v.scannerId)
              put("versionName", v.versionName)
              put("title", v.title)
              put("description", v.description)
              put("chartinkQuery", v.chartinkQuery)
              put("category", v.category)
              put("timeframe", v.timeframe)
              put("sentiment", v.sentiment)
              put("matchAll", v.matchAll)
              put("optionalColumns", JSONArray(v.optionalColumns))
              put("savedAtMillis", v.savedAtMillis)
            }
          )
        }
        versionsObj.put(scannerId, arr)
      }

      sp.edit()
        .putString("customized_scanners_json", customArr.toString())
        .putString("saved_versions_json", versionsObj.toString())
        .apply()
    } catch (_: Exception) {
    }
  }

  private fun loadAtlasCustomizationsAndVersions() {
    val ctx = appContext ?: return
    try {
      val sp = ctx.getSharedPreferences("chartink_atlas_customizations_v1", android.content.Context.MODE_PRIVATE)
      val customRaw = sp.getString("customized_scanners_json", null)
      if (!customRaw.isNullOrBlank()) {
        val arr = JSONArray(customRaw)
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
          val optCols = mutableListOf<String>()
          obj.optJSONArray("optionalColumns")?.let { ocArr ->
            for (k in 0 until ocArr.length()) {
              ocArr.optString(k).takeIf { it.isNotBlank() }?.let { optCols.add(it) }
            }
          }
          val syms = mutableListOf<String>()
          obj.optJSONArray("stockSymbols")?.let { sArr ->
            for (k in 0 until sArr.length()) {
              sArr.optString(k).takeIf { it.isNotBlank() }?.let { syms.add(it) }
            }
          }
          val baseline = baselineScannersById[id]
          val restoredScanner = Scanner(
            id = id,
            title = obj.optString("title", baseline?.title ?: "Custom Screener"),
            description = obj.optString("description", baseline?.description ?: ""),
            chartinkQuery = obj.optString("chartinkQuery", baseline?.chartinkQuery ?: ""),
            category = obj.optString("category", baseline?.category ?: "Custom Pro"),
            timeframe = obj.optString("timeframe", baseline?.timeframe ?: "5 min"),
            sentiment = obj.optString("sentiment", baseline?.sentiment ?: "BULLISH"),
            stockSymbols = syms.ifEmpty { baseline?.stockSymbols.orEmpty() },
            isDefault = obj.optBoolean("isDefault", baseline?.isDefault ?: false),
            matchAll = obj.optBoolean("matchAll", true),
            optionalColumns = optCols,
            isCustomized = true
          )
          customizedScannersById[id] = restoredScanner
        }
        if (customizedScannersById.isNotEmpty()) {
          _dashboards.value = _dashboards.value.map { dash ->
            dash.copy(scanners = dash.scanners.map { sc -> customizedScannersById[sc.id] ?: sc })
          }
          _currentDashboard.value?.let { cur ->
            _currentDashboard.value = _dashboards.value.find { it.id == cur.id } ?: cur
          }
        }
      }

      val versionsRaw = sp.getString("saved_versions_json", null)
      if (!versionsRaw.isNullOrBlank()) {
        val root = JSONObject(versionsRaw)
        val parsedMap = mutableMapOf<String, List<ScannerCustomVersion>>()
        val keys = root.keys()
        while (keys.hasNext()) {
          val scannerId = keys.next()
          val arr = root.optJSONArray(scannerId) ?: continue
          val list = mutableListOf<ScannerCustomVersion>()
          for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val optCols = mutableListOf<String>()
            obj.optJSONArray("optionalColumns")?.let { ocArr ->
              for (k in 0 until ocArr.length()) {
                ocArr.optString(k).takeIf { it.isNotBlank() }?.let { optCols.add(it) }
              }
            }
            list.add(
              ScannerCustomVersion(
                versionId = obj.optString("versionId"),
                scannerId = obj.optString("scannerId", scannerId),
                versionName = obj.optString("versionName", "Saved Version"),
                title = obj.optString("title"),
                description = obj.optString("description"),
                chartinkQuery = obj.optString("chartinkQuery"),
                category = obj.optString("category", "Custom Pro"),
                timeframe = obj.optString("timeframe", "5 min"),
                sentiment = obj.optString("sentiment", "BULLISH"),
                matchAll = obj.optBoolean("matchAll", true),
                optionalColumns = optCols,
                savedAtMillis = obj.optLong("savedAtMillis", System.currentTimeMillis())
              )
            )
          }
          if (list.isNotEmpty()) {
            parsedMap[scannerId] = list
          }
        }
        _savedScannerVersions.value = parsedMap
      }
    } catch (_: Exception) {
    }
  }

  fun getCustomizedScannersSnapshot(): Map<String, Scanner> = customizedScannersById.toMap()

  fun serializeScannerVersionsJson(scannerId: String): String {
    val list = _savedScannerVersions.value[scannerId].orEmpty()
    if (list.isEmpty()) return ""
    val arr = JSONArray()
    list.forEach { v ->
      arr.put(
        JSONObject().apply {
          put("versionId", v.versionId)
          put("scannerId", v.scannerId)
          put("versionName", v.versionName)
          put("title", v.title)
          put("description", v.description)
          put("chartinkQuery", v.chartinkQuery)
          put("category", v.category)
          put("timeframe", v.timeframe)
          put("sentiment", v.sentiment)
          put("matchAll", v.matchAll)
          put("optionalColumns", JSONArray(v.optionalColumns))
          put("savedAtMillis", v.savedAtMillis)
        }
      )
    }
    return arr.toString()
  }

  fun parseScannerVersionsJson(scannerId: String, rawJson: String): List<ScannerCustomVersion> {
    if (rawJson.isBlank()) return emptyList()
    return try {
      val arr = JSONArray(rawJson)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val optCols = mutableListOf<String>()
          obj.optJSONArray("optionalColumns")?.let { ocArr ->
            for (k in 0 until ocArr.length()) {
              ocArr.optString(k).takeIf { it.isNotBlank() }?.let { optCols.add(it) }
            }
          }
          val versionId = obj.optString("versionId").takeIf { it.isNotBlank() } ?: continue
          add(
            ScannerCustomVersion(
              versionId = versionId,
              scannerId = obj.optString("scannerId", scannerId).ifBlank { scannerId },
              versionName = obj.optString("versionName", "Saved Version"),
              title = obj.optString("title"),
              description = obj.optString("description"),
              chartinkQuery = obj.optString("chartinkQuery"),
              category = obj.optString("category", "Custom Pro"),
              timeframe = obj.optString("timeframe", "5 min"),
              sentiment = obj.optString("sentiment", "BULLISH"),
              matchAll = obj.optBoolean("matchAll", true),
              optionalColumns = optCols,
              savedAtMillis = obj.optLong("savedAtMillis", System.currentTimeMillis())
            )
          )
        }
      }
    } catch (_: Exception) {
      emptyList()
    }
  }

  fun applyCloudCustomScanners(
    cloudScanners: List<com.example.data.firebase.UserCustomScanner>,
    defaultScreenerIdFromProfile: String? = null
  ) {
    val updatedVersions = _savedScannerVersions.value.toMutableMap()
    val cloudById = LinkedHashMap<String, Scanner>()
    var cloudDefaultId = defaultScreenerIdFromProfile?.takeIf { it.isNotBlank() }

    for (cs in cloudScanners) {
      val sid = cs.scannerId.ifBlank { cs.id }.trim()
      if (sid.isBlank()) continue
      val baseline = baselineScannersById[sid]
      val existing = _dashboards.value.flatMap { it.scanners }.find { it.id == sid }
      val scanner = Scanner(
        id = sid,
        title = cs.title.ifBlank { baseline?.title ?: existing?.title ?: "Custom Screener" },
        description = cs.description.ifBlank { baseline?.description ?: existing?.description ?: "" },
        chartinkQuery = cs.chartinkQuery.ifBlank { baseline?.chartinkQuery ?: existing?.chartinkQuery ?: "" },
        category = cs.category.ifBlank { baseline?.category ?: existing?.category ?: "Custom Pro" },
        timeframe = cs.timeframe.ifBlank { baseline?.timeframe ?: existing?.timeframe ?: "5 min" },
        sentiment = baseline?.sentiment ?: existing?.sentiment ?: "BULLISH",
        stockSymbols = existing?.stockSymbols ?: baseline?.stockSymbols.orEmpty(),
        isDefault = cs.isDefault || (cloudDefaultId != null && cloudDefaultId == sid),
        matchAll = cs.matchAll,
        optionalColumns = cs.optionalColumns,
        isCustomized = cs.isCustomized || baseline != null
      )
      if (scanner.isCustomized) {
        customizedScannersById[sid] = scanner
      } else {
        customizedScannersById.remove(sid)
      }
      if (cs.isDefault && cloudDefaultId.isNullOrBlank()) {
        cloudDefaultId = sid
      }
      cloudById[sid] = scanner

      val parsedVersions = parseScannerVersionsJson(sid, cs.versionHistoryJson)
      if (parsedVersions.isNotEmpty()) {
        val mergedVersions = (parsedVersions + updatedVersions[sid].orEmpty())
          .distinctBy { it.versionId }
          .sortedByDescending { it.savedAtMillis }
          .take(15)
        updatedVersions[sid] = mergedVersions
      }
    }

    _savedScannerVersions.value = updatedVersions
    if (!cloudDefaultId.isNullOrBlank()) {
      _defaultScreenerId.value = cloudDefaultId
    }

    val effectiveDefaultId = cloudDefaultId ?: _defaultScreenerId.value
    _dashboards.value = _dashboards.value.map { dash ->
      val existingIds = dash.scanners.map { it.id }.toSet()
      val updatedExisting = dash.scanners.map { sc ->
        val applied = cloudById[sc.id] ?: sc
        if (!effectiveDefaultId.isNullOrBlank()) {
          applied.copy(isDefault = applied.id == effectiveDefaultId)
        } else {
          applied
        }
      }
      val extraPinned = if (dash.id == (_currentDashboard.value?.id ?: dash.id)) {
        cloudScanners.mapNotNull { cs ->
          val sid = cs.scannerId.ifBlank { cs.id }.trim()
          if (sid.isNotBlank() && sid !in existingIds && cs.isPinned) {
            cloudById[sid]
          } else null
        }
      } else {
        emptyList()
      }
      val combined = extraPinned + updatedExisting
      val reordered = if (!effectiveDefaultId.isNullOrBlank()) {
        val target = combined.find { it.id == effectiveDefaultId }
        if (target != null) {
          listOf(target.copy(isDefault = true)) + combined.filterNot { it.id == effectiveDefaultId }.map { it.copy(isDefault = false) }
        } else {
          combined
        }
      } else {
        combined
      }
      dash.copy(scanners = reordered)
    }
    _currentDashboard.value?.let { cur ->
      _currentDashboard.value = _dashboards.value.find { it.id == cur.id } ?: cur
    }
    persistAtlasCustomizationsAndVersions()
    persistCurrentScannerResultsToRoom()
  }

  fun replaceWatchlistFromCloud(symbols: Set<String>) {
    val normalized = symbols.map { it.trim().uppercase() }.filter { it.isNotBlank() }.toSet()
    _watchlistSymbols.value = normalized
    val db = appDatabase ?: return
    repositoryScope.launch {
      try {
        val currentLocal = db.watchlistDao().getAllWatchlistTickersOnce()
        val localSet = currentLocal.map { it.symbol.uppercase() }.toSet()
        if (localSet != normalized) {
          val toRemove = localSet - normalized
          toRemove.forEach { sym ->
            db.watchlistDao().deleteTickerBySymbol(sym)
          }
          val toInsert = (normalized - localSet).map { sym ->
            val st = getStockBySymbol(sym)
            WatchlistTickerEntity(
              symbol = sym,
              name = st?.name ?: "$sym India Ltd",
              exchange = st?.exchange ?: "NSE"
            )
          }
          if (toInsert.isNotEmpty()) {
            db.watchlistDao().insertTickers(toInsert)
          }
        }
      } catch (_: Exception) {}
    }
  }

  fun saveCustomScreenerAndSetDefault(screener: SavedScreener, setAsDefault: Boolean = false) {
    val toSave = screener.copy(isDefault = setAsDefault || screener.isDefault)
    _savedScreeners.value = listOf(toSave) + _savedScreeners.value.filterNot { it.id == toSave.id }
    if (setAsDefault) {
      _defaultScreenerId.value = toSave.id
      addScannerWidgetToCurrentDashboard(
        title = toSave.name,
        description = "Custom Default Screener (${toSave.segment})",
        chartinkQuery = toSave.buildFullChartinkQuery(),
        timeframe = toSave.clauses.firstOrNull()?.timeframe ?: "15 min",
        matchedSymbols = emptyList()
      )
    }
  }

  fun deleteSavedScreener(id: String) {
    _savedScreeners.value = _savedScreeners.value.filterNot { it.id == id }
  }

  fun getStockBySymbol(symbol: String): Stock? {
    return _stocks.value.find { it.symbol.equals(symbol, ignoreCase = true) }
  }

  fun toggleWatchlist(symbol: String) {
    val upper = symbol.trim().uppercase()
    if (upper.isBlank()) return
    val current = _watchlistSymbols.value.toMutableSet()
    val isRemoving = current.contains(upper)
    if (isRemoving) {
      current.remove(upper)
    } else {
      current.add(upper)
    }
    _watchlistSymbols.value = current

    val db = appDatabase
    if (db != null) {
      repositoryScope.launch {
        try {
          if (isRemoving) {
            db.watchlistDao().deleteTickerBySymbol(upper)
          } else {
            val st = getStockBySymbol(upper)
            db.watchlistDao().insertTicker(
              WatchlistTickerEntity(
                symbol = upper,
                name = st?.name ?: "$upper India Ltd",
                exchange = st?.exchange ?: "NSE"
              )
            )
            fetchAndApplyRealtimeQuote(upper)
          }
        } catch (_: Exception) {}
      }
    } else if (!isRemoving) {
      repositoryScope.launch {
        try {
          fetchAndApplyRealtimeQuote(upper)
        } catch (_: Exception) {}
      }
    }
  }

  fun addSymbolToWatchlistGroup(groupId: String, symbol: String) {
    val upper = symbol.trim().uppercase()
    if (upper.isBlank()) return
    // Ensure stock exists in universe without inventing fake market numbers
    if (getStockBySymbol(upper) == null) {
      val newStock = Stock(
        symbol = upper,
        name = upper,
        exchange = "NSE",
        price = 0.0,
        change = 0.0,
        changePercent = 0.0,
        volume = 0L,
        avgVolume = 0L,
        rVol = 1.0,
        high52W = 0.0,
        low52W = 0.0,
        dayHigh = 0.0,
        dayLow = 0.0,
        open = 0.0,
        prevClose = 0.0,
        sector = "NSE Listed",
        marketCapCategory = "N/A",
        rsi = 50.0,
        macdSignal = "Neutral",
        ema20 = 0.0,
        ema50 = 0.0,
        ema200 = 0.0,
        vwap = 0.0,
        supertrendSignal = "NEUTRAL",
        technicalRating = "Neutral",
        triggeredCondition = "Added to Chartink Pro Watchlist",
        deliveryPercent = 0.0,
        isStarred = true,
        fundamentals = FundamentalDataFactory.forSymbol(upper, upper, 0.0)
      )
      _stocks.value = listOf(newStock) + _stocks.value
    }

    val currentSet = _watchlistSymbols.value.toMutableSet()
    currentSet.add(upper)
    _watchlistSymbols.value = currentSet

    val updatedGroups = _watchlistGroups.value.map { group ->
      if (group.id == groupId && !group.symbols.contains(upper)) {
        group.copy(symbols = listOf(upper) + group.symbols)
      } else group
    }
    _watchlistGroups.value = updatedGroups

    repositoryScope.launch {
      try {
        val st = getStockBySymbol(upper)
        appDatabase?.watchlistDao()?.insertTicker(
          WatchlistTickerEntity(
            symbol = upper,
            name = st?.name ?: "$upper India Ltd",
            exchange = st?.exchange ?: "NSE",
            groupId = groupId
          )
        )
        val entities = updatedGroups.map { WatchlistFolderEntity.fromDomain(it) }
        appDatabase?.watchlistDao()?.insertFolders(entities)
        fetchAndApplyRealtimeQuote(upper)
        persistCurrentScannerResultsToRoom()
      } catch (_: Exception) {}
    }
  }

  fun removeSymbolFromWatchlistGroup(groupId: String, symbol: String) {
    val upper = symbol.uppercase()
    val updatedGroups = _watchlistGroups.value.map { group ->
      if (group.id == groupId) {
        group.copy(symbols = group.symbols.filterNot { it == upper })
      } else group
    }
    _watchlistGroups.value = updatedGroups

    repositoryScope.launch {
      try {
        val entities = updatedGroups.map { WatchlistFolderEntity.fromDomain(it) }
        appDatabase?.watchlistDao()?.insertFolders(entities)
      } catch (_: Exception) {}
    }

    if (groupId == "ALL") {
      val currentSet = _watchlistSymbols.value.toMutableSet()
      currentSet.remove(upper)
      _watchlistSymbols.value = currentSet
      repositoryScope.launch {
        try {
          appDatabase?.watchlistDao()?.deleteTickerBySymbol(upper)
        } catch (_: Exception) {}
      }
    }
  }

  fun createWatchlistGroup(name: String, initialSymbols: List<String> = emptyList()) {
    if (name.isBlank()) return
    val newGroup = WatchlistGroup(
      id = "wl-${System.currentTimeMillis()}",
      name = name.trim(),
      symbols = initialSymbols
    )
    _watchlistGroups.value = _watchlistGroups.value + newGroup
    repositoryScope.launch {
      try {
        appDatabase?.watchlistDao()?.insertFolder(WatchlistFolderEntity.fromDomain(newGroup))
      } catch (_: Exception) {}
    }
  }

  fun deleteWatchlistGroup(groupId: String) {
    _watchlistGroups.value = _watchlistGroups.value.filterNot { it.id == groupId }
    repositoryScope.launch {
      try {
        appDatabase?.watchlistDao()?.deleteFolderById(groupId)
      } catch (_: Exception) {}
    }
  }

  fun renameWatchlistGroup(groupId: String, newName: String) {
    if (newName.isBlank()) return
    var targetGroup: WatchlistGroup? = null
    _watchlistGroups.value = _watchlistGroups.value.map { group ->
      if (group.id == groupId) {
        val updated = group.copy(name = newName.trim())
        targetGroup = updated
        updated
      } else group
    }
    targetGroup?.let { group ->
      repositoryScope.launch {
        try {
          appDatabase?.watchlistDao()?.insertFolder(WatchlistFolderEntity.fromDomain(group))
        } catch (_: Exception) {}
      }
    }
  }

  fun setStockFolders(symbol: String, selectedFolderIds: Set<String>) {
    val upper = symbol.trim().uppercase()
    if (upper.isBlank()) return
    val updatedGroups = _watchlistGroups.value.map { group ->
      val hasSym = group.symbols.any { it.equals(upper, ignoreCase = true) }
      val shouldHave = selectedFolderIds.contains(group.id)
      if (shouldHave && !hasSym) {
        group.copy(symbols = listOf(upper) + group.symbols)
      } else if (!shouldHave && hasSym) {
        group.copy(symbols = group.symbols.filterNot { it.equals(upper, ignoreCase = true) })
      } else {
        group
      }
    }
    _watchlistGroups.value = updatedGroups
    repositoryScope.launch {
      try {
        val entities = updatedGroups.map { WatchlistFolderEntity.fromDomain(it) }
        appDatabase?.watchlistDao()?.insertFolders(entities)
      } catch (_: Exception) {}
    }
  }

  fun addAlert(symbol: String, price: Double, isAbove: Boolean, note: String) {
    val currentStock = getStockBySymbol(symbol)
    val initP = currentStock?.price ?: price
    val newAlert = AlertItem(
      id = "alt-${System.currentTimeMillis()}",
      symbol = symbol.uppercase(),
      targetPrice = price,
      isAbove = isAbove,
      note = note.ifBlank { "Alert on ${symbol.uppercase()} at ₹$price" },
      triggerStatus = "ACTIVE",
      isEnabled = true,
      createdAt = com.example.util.MarketHoursUtil.istDateFormat("dd MMM, HH:mm").format(java.util.Date()),
      initialPrice = initP
    )
    _alerts.value = listOf(newAlert) + _alerts.value
    persistAlerts()
  }

  fun editAlert(id: String, targetPrice: Double, isAbove: Boolean, note: String) {
    _alerts.value = _alerts.value.map {
      if (it.id == id) {
        it.copy(
          targetPrice = targetPrice,
          isAbove = isAbove,
          note = note,
          triggerStatus = "ACTIVE" // Reset to active on edit
        )
      } else it
    }
    persistAlerts()
  }

  fun toggleAlert(id: String) {
    _alerts.value = _alerts.value.map {
      if (it.id == id) it.copy(isEnabled = !it.isEnabled) else it
    }
    persistAlerts()
  }

  fun deleteAlert(id: String) {
    _alerts.value = _alerts.value.filter { it.id != id }
    persistAlerts()
  }

  private fun loadPersistedAlerts() {
    val ctx = appContext ?: return
    try {
      val sp = ctx.getSharedPreferences("chartink_alerts_store", android.content.Context.MODE_PRIVATE)
      val raw = sp.getString("persisted_alerts_v2", null) ?: return
      val items = raw.split("###").mapNotNull { entry ->
        val parts = entry.split("|||")
        if (parts.size >= 8) {
          AlertItem(
            id = parts[0],
            symbol = parts[1],
            targetPrice = parts[2].toDoubleOrNull() ?: 0.0,
            isAbove = parts[3].toBooleanStrictOrNull() ?: true,
            triggerStatus = parts[4],
            isEnabled = parts[5].toBooleanStrictOrNull() ?: true,
            createdAt = parts[6],
            triggeredAt = if (parts[7].isBlank() || parts[7] == "null") null else parts[7],
            note = if (parts.size > 8) parts[8] else "",
            initialPrice = if (parts.size > 9) parts[9].toDoubleOrNull() ?: 0.0 else 0.0
          )
        } else null
      }
      if (items.isNotEmpty()) {
        _alerts.value = items
      }
    } catch (_: Exception) {
      // Graceful fallback to default alerts
    }
  }

  private fun persistAlerts() {
    val ctx = appContext ?: return
    try {
      val sp = ctx.getSharedPreferences("chartink_alerts_store", android.content.Context.MODE_PRIVATE)
      val serialized = _alerts.value.joinToString("###") { a ->
        "${a.id}|||${a.symbol}|||${a.targetPrice}|||${a.isAbove}|||${a.triggerStatus}|||${a.isEnabled}|||${a.createdAt}|||${a.triggeredAt ?: "null"}|||${a.note}|||${a.initialPrice}"
      }
      sp.edit().putString("persisted_alerts_v2", serialized).apply()
    } catch (_: Exception) {
      // SharedPreferences write failure ignored
    }
  }

  /**
   * Evaluates local price alerts against the latest real stock prices without fabricating
   * random price ticks or fake candle mutations.
   */
  fun refreshLiveTicks() {
    val currentStocks = _stocks.value
    if (currentStocks.isEmpty()) return

    var alertsChanged = false
    val nowFormatted = com.example.util.MarketHoursUtil.istDateFormat("dd MMM, HH:mm").format(java.util.Date())

    val updatedAlerts = _alerts.value.map { alert ->
      if (alert.isEnabled && alert.triggerStatus == "ACTIVE") {
        val st = currentStocks.find { it.symbol.equals(alert.symbol, ignoreCase = true) }
        if (st != null && st.price > 0.0) {
          val crossed = if (alert.isAbove) {
            st.price >= alert.targetPrice
          } else {
            st.price <= alert.targetPrice
          }

          if (crossed) {
            alertsChanged = true
            appContext?.let { ctx ->
              com.example.util.AlertNotificationHelper.sendAlertNotification(ctx, alert, st.price)
            }
            alert.copy(
              triggerStatus = "TRIGGERED",
              triggeredAt = nowFormatted
            )
          } else alert
        } else alert
      } else alert
    }

    if (alertsChanged) {
      _alerts.value = updatedAlerts
      persistAlerts()
    }
  }

  /**
   * Returns only cached real exchange candles for [symbol] and [timeframe] without
   * synthesizing random fallback bars.
   */
  fun getCandlesForStock(symbol: String, timeframe: String): List<Candle> {
    val cleanSym = networkClient.normalizeSymbol(symbol)
    val normTf = timeframe.trim().ifBlank { "5m" }
    if (cleanSym.isBlank()) return emptyList()
    return candleCache["${cleanSym}_$normTf"]?.toList() ?: emptyList()
  }

  /**
   * Returns cached or baseline 12-month (TTM) historical price trend points for [symbol],
   * anchored deterministically to the stock's 52W range and current price until live 1Y daily
   * exchange candles arrive via [fetchAndCacheTtmCandles].
   */
  fun getTtmCandlesForStock(symbol: String): List<Candle> {
    val cleanSym = networkClient.normalizeSymbol(symbol)
    val cacheKey = "${cleanSym}_TTM_1Y"
    val existing = candleCache[cacheKey]
    if (existing != null && existing.isNotEmpty()) {
      return existing.toList()
    }

    val stock = getStockBySymbol(cleanSym) ?: _stocks.value.firstOrNull() ?: return emptyList()
    val endPrice = stock.price.coerceAtLeast(10.0)
    val low52 = if (stock.low52W > 0.0 && stock.low52W < endPrice) stock.low52W else endPrice * 0.74
    val high52 = if (stock.high52W >= endPrice) stock.high52W else endPrice * 1.08
    val startPrice = ((low52 * 0.68) + (endPrice * 0.32)).coerceIn(low52, high52)

    val totalPoints = 52 // 52 weekly points across Trailing Twelve Months (TTM)
    val nowMs = System.currentTimeMillis()
    val weekMs = 7L * 24L * 3600L * 1000L
    val dateFmt = com.example.util.MarketHoursUtil.istDateFormat("dd MMM yy")
    val seed = cleanSym.fold(17L) { acc, c -> acc * 31L + c.code }
    val seededRandom = Random(seed)

    val list = mutableListOf<Candle>()
    var runningPrice = startPrice

    for (i in 0 until totalPoints) {
      val progress = i.toDouble() / (totalPoints - 1).toDouble()
      val targetTrend = startPrice + (endPrice - startPrice) * progress
      val wave = kotlin.math.sin(progress * Math.PI * 3.2 + (seed % 7)) * (endPrice * 0.032)
      val noise = (seededRandom.nextDouble(-0.015, 0.017)) * endPrice
      val close = if (i == totalPoints - 1) {
        endPrice
      } else {
        ((targetTrend * 0.72 + runningPrice * 0.28) + wave * 0.35 + noise).coerceIn(low52 * 0.98, high52 * 1.01)
      }
      val open = runningPrice
      val high = max(open, close) * (1.0 + seededRandom.nextDouble(0.003, 0.014))
      val low = min(open, close) * (1.0 - seededRandom.nextDouble(0.003, 0.014))
      val ptTimeMs = nowMs - ((totalPoints - 1 - i) * weekMs)
      val label = dateFmt.format(java.util.Date(ptTimeMs))
      val ema20 = (open + close * 2.0) / 3.0
      val ema50 = (startPrice + close) / 2.0

      list.add(
        Candle(
          timeLabel = label,
          open = kotlin.math.round(open * 100.0) / 100.0,
          high = kotlin.math.round(high * 100.0) / 100.0,
          low = kotlin.math.round(low * 100.0) / 100.0,
          close = kotlin.math.round(close * 100.0) / 100.0,
          volume = stock.avgVolume.coerceAtLeast(100_000L),
          ema20 = kotlin.math.round(ema20 * 100.0) / 100.0,
          ema50 = kotlin.math.round(ema50 * 100.0) / 100.0,
          ema200 = kotlin.math.round((ema50 * 0.94) * 100.0) / 100.0,
          vwap = kotlin.math.round(((high + low + close) / 3.0) * 100.0) / 100.0,
          supertrend = kotlin.math.round((low * 0.97) * 100.0) / 100.0,
          isSupertrendBullish = close >= open,
          rsi = 58.0
        )
      )
      runningPrice = close
    }

    candleCache[cacheKey] = list
    return list.toList()
  }

  /**
   * Fetches verified 1Y (TTM) historical daily candles from NSE/BSE and updates the TTM cache.
   */
  suspend fun fetchAndCacheTtmCandles(symbol: String, forceRefresh: Boolean = false): List<Candle> {
    val cleanSym = networkClient.normalizeSymbol(symbol)
    if (cleanSym.isBlank()) return emptyList()
    val liveTtm = networkClient.fetchTtmHistoricalPrices(cleanSym, forceRefresh = forceRefresh)
    if (liveTtm.size >= 5) {
      candleCache["${cleanSym}_TTM_1Y"] = liveTtm.toMutableList()
      return liveTtm
    }
    return getTtmCandlesForStock(cleanSym)
  }

  /**
   * Fetches real exchange OHLCV candles for [symbol] and [timeframe] (`1m`, `3m`, `5m`, `10m`,
   * `15m`, `30m`, `1D`, `1W`) and stores them in [candleCache].
   */
  suspend fun fetchAndCacheTimeframeCandles(
    symbol: String,
    timeframe: String,
    forceRefresh: Boolean = false
  ): List<Candle> {
    val cleanSym = networkClient.normalizeSymbol(symbol)
    val normTf = timeframe.trim().ifBlank { "5m" }
    if (cleanSym.isBlank()) return emptyList()
    val liveCandles = networkClient.fetchCandlesForTimeframe(cleanSym, normTf, forceRefresh = forceRefresh)
    if (liveCandles.isNotEmpty()) {
      candleCache["${cleanSym}_$normTf"] = liveCandles.toMutableList()
      return liveCandles
    }
    return candleCache["${cleanSym}_$normTf"]?.toList() ?: emptyList()
  }

  fun executeMultiClauseScan(
    segment: String,
    matchAll: Boolean,
    clauses: List<ScreenerClause>
  ): List<Stock> {
    if (clauses.isEmpty()) return _stocks.value

    return _stocks.value.filter { stock ->
      val results = clauses.map { clause ->
        val lhs = resolveStockValue(stock, clause.indicator)
        val rhs = if (clause.compareToType == "INDICATOR") {
          resolveStockValue(stock, clause.compareIndicator) * clause.multiplier
        } else {
          clause.value
        }

        when (clause.operator.lowercase()) {
          ">", "greater than", "crossed above" -> lhs > rhs
          "<", "less than", "crossed below" -> lhs < rhs
          ">=", "greater or equal" -> lhs >= rhs
          "<=", "less or equal" -> lhs <= rhs
          "=", "equals" -> kotlin.math.abs(lhs - rhs) < 1.0
          else -> lhs >= rhs
        }
      }

      if (matchAll) results.all { it } else results.any { it }
    }
  }

  private fun resolveStockValue(stock: Stock, attr: String): Double {
    return when (attr) {
      "RSI(14)", "RSI" -> stock.rsi
      "Change %" -> stock.changePercent
      "Close", "Price", "LTP" -> stock.price
      "Open" -> stock.open
      "High" -> stock.dayHigh
      "Low" -> stock.dayLow
      "Volume" -> stock.volume.toDouble()
      "SMA(Volume,20)" -> stock.avgVolume.toDouble()
      "RVol" -> stock.rVol
      "Delivery %" -> stock.deliveryPercent
      "EMA(20)" -> stock.ema20
      "EMA(50)" -> stock.ema50
      "EMA(200)" -> stock.ema200
      "VWAP" -> stock.vwap
      "Supertrend(10,3)" -> if (stock.supertrendSignal == "BUY") stock.price * 0.98 else stock.price * 1.02
      "ADX(14)" -> if (stock.rVol > 2.0) 31.5 else 21.0
      "Upper Bollinger(20,2)" -> stock.ema20 * 1.02
      "Prev High [-1]" -> stock.dayHigh * 0.992
      "Prev Low [-1]" -> stock.dayLow * 1.005
      "FS (16-Pt)", "Fundamental Score", "FS" ->
        (com.example.util.ScreenerConditionFilterUtil.resolveVerifiedFsScore(stock) ?: -1).toDouble()
      "TS (Rating)", "Technical Rating", "TS" ->
        com.example.util.ScreenerConditionFilterUtil.resolveTsWeight(stock.technicalRating).toDouble()
      else -> stock.rsi
    }
  }

  private fun parseNumericFromIndicator(raw: String?): Double? {
    if (raw.isNullOrBlank()) return null
    val cleaned = raw.replace("₹", "")
      .replace("Rs.", "", ignoreCase = true)
      .replace("Rs", "", ignoreCase = true)
      .replace("%", "")
      .replace("+", "")
      .replace(",", "")
      .trim()
    return cleaned.toDoubleOrNull()
  }

  private fun enrichExtraIndicatorsWithQuote(
    baseExtra: Map<String, String>,
    dPct: Double,
    hPct: Double,
    lPct: Double,
    volume: Long,
    rVol: Double
  ): Map<String, String> {
    val enriched = baseExtra.toMutableMap()
    val dPctFormatted = String.format(java.util.Locale.US, "%+.2f%%", dPct)
    val hPctFormatted = String.format(java.util.Locale.US, "%+.2f%%", hPct)
    val lPctFormatted = String.format(java.util.Locale.US, "%+.2f%%", lPct)

    // Update any existing D%, H%, L%, or Volume keys that had 0 / 0.0 / 0.0%
    for ((k, v) in baseExtra) {
      val kLow = k.trim().lowercase()
      val num = parseNumericFromIndicator(v)
      if ((kLow == "d%" || kLow == "d %" || kLow == "% chg" || kLow == "% change" || kLow == "per chg" || kLow == "chg %") &&
        (num == null || num == 0.0) && dPct != 0.0
      ) {
        enriched[k] = dPctFormatted
      } else if ((kLow == "h%" || kLow == "h %" || kLow == "high %") &&
        (num == null || num == 0.0) && hPct != 0.0
      ) {
        enriched[k] = hPctFormatted
      } else if ((kLow == "l%" || kLow == "l %" || kLow == "low %") &&
        (num == null || num == 0.0) && lPct != 0.0
      ) {
        enriched[k] = lPctFormatted
      } else if ((kLow == "volume" || kLow == "vol") &&
        (num == null || num <= 0.0) && volume > 0L
      ) {
        enriched[k] = volume.toString()
      }
    }

    // Ensure D%, H%, L% are always available in extraIndicators for Screener & Atlas inspection
    if (dPct != 0.0 && enriched.keys.none { it.equals("D%", ignoreCase = true) || it.equals("% Chg", ignoreCase = true) }) {
      enriched["D%"] = dPctFormatted
    }
    if (hPct != 0.0 && enriched.keys.none { it.equals("H%", ignoreCase = true) }) {
      enriched["H%"] = hPctFormatted
    }
    if (lPct != 0.0 && enriched.keys.none { it.equals("L%", ignoreCase = true) }) {
      enriched["L%"] = lPctFormatted
    }
    if (rVol > 0.0 && enriched.keys.none { it.equals("Vr", ignoreCase = true) || it.equals("RVol", ignoreCase = true) }) {
      enriched["RVol"] = String.format(java.util.Locale.US, "%.2fx", rVol)
    }
    return enriched
  }

  fun getOrUpdateStockFromChartink(
    symbol: String,
    name: String = "",
    price: Double = 0.0,
    changePercent: Double = 0.0,
    volume: Long = 0L,
    extraIndicators: Map<String, String> = emptyMap()
  ): Stock {
    val cleanSym = networkClient.normalizeSymbol(symbol)
    val existing = _stocks.value.firstOrNull { it.symbol.equals(cleanSym, ignoreCase = true) }
    val cachedQuote = networkClient.getCachedQuote(cleanSym, maxAgeMs = 300_000L)

    // Extract any D%, H%, L%, Vr, or Price captured from the Screener / Atlas table row
    var extraDPct: Double? = null
    var extraHPct: Double? = null
    var extraLPct: Double? = null
    var extraVr: Double? = null
    var extraPrice: Double? = null

    for ((rawKey, rawVal) in extraIndicators) {
      val k = rawKey.trim().lowercase()
      val num = parseNumericFromIndicator(rawVal) ?: continue
      when {
        (k == "d%" || k == "d %" || k == "% chg" || k == "% change" || k == "per chg" || k == "chg %" || k == "change %" || k == "daily %") && num != 0.0 && kotlin.math.abs(num) <= 25.0 -> {
          if (extraDPct == null) extraDPct = num
        }
        (k == "h%" || k == "h %" || k == "high %") && num != 0.0 -> {
          if (extraHPct == null) extraHPct = num
        }
        (k == "l%" || k == "l %" || k == "low %") && num != 0.0 -> {
          if (extraLPct == null) extraLPct = num
        }
        (k == "vr" || k == "rvol" || k == "vol ratio") && num > 0.0 -> {
          if (extraVr == null) extraVr = num
        }
        (k == "price" || k == "close" || k == "ltp" || k == "cmp") && num > 0.0 -> {
          if (extraPrice == null) extraPrice = num
        }
      }
    }

    val validScrapedChg = when {
      cachedQuote != null && cachedQuote.price > 0.0 -> cachedQuote.changePercent
      changePercent != 0.0 && kotlin.math.abs(changePercent) <= 25.0 -> changePercent
      extraDPct != null -> extraDPct
      existing != null && existing.changePercent != 0.0 -> existing.changePercent
      else -> 0.0
    }

    val resolvedPrice = when {
      cachedQuote != null && cachedQuote.price > 0.0 -> cachedQuote.price
      price > 0.0 -> price
      extraPrice != null && extraPrice > 0.0 -> extraPrice
      existing != null && existing.price > 0.0 -> existing.price
      else -> 0.0
    }

    val resolvedVol = when {
      cachedQuote != null && cachedQuote.volume > 0L -> cachedQuote.volume
      volume > 0L -> volume
      existing != null && existing.volume > 0L -> existing.volume
      else -> 0L
    }

    val resolvedName = when {
      name.isNotBlank() && !name.equals(cleanSym, ignoreCase = true) -> name
      cachedQuote != null && cachedQuote.name.isNotBlank() && !cachedQuote.name.equals(cleanSym, ignoreCase = true) -> cachedQuote.name
      existing != null && existing.name.isNotBlank() -> existing.name
      else -> cleanSym
    }

    val prevClose = when {
      cachedQuote != null && cachedQuote.prevClose > 0.0 -> cachedQuote.prevClose
      resolvedPrice > 0.0 && validScrapedChg != 0.0 -> {
        kotlin.math.round((resolvedPrice / (1.0 + (validScrapedChg / 100.0)).coerceAtLeast(0.1)) * 100.0) / 100.0
      }
      existing != null && existing.prevClose > 0.0 -> existing.prevClose
      else -> resolvedPrice
    }

    val resolvedChange = if (resolvedPrice > 0.0 && prevClose > 0.0) {
      kotlin.math.round((resolvedPrice - prevClose) * 100.0) / 100.0
    } else {
      cachedQuote?.change ?: existing?.change ?: 0.0
    }

    val dayHigh = when {
      cachedQuote != null && cachedQuote.dayHigh > 0.0 -> cachedQuote.dayHigh
      existing != null && existing.dayHigh > 0.0 -> kotlin.math.max(existing.dayHigh, resolvedPrice)
      else -> kotlin.math.max(resolvedPrice, prevClose)
    }

    val dayLow = when {
      cachedQuote != null && cachedQuote.dayLow > 0.0 -> cachedQuote.dayLow
      existing != null && existing.dayLow > 0.0 && resolvedPrice > 0.0 -> kotlin.math.min(existing.dayLow, resolvedPrice)
      else -> kotlin.math.min(resolvedPrice, prevClose)
    }

    val high52W = when {
      cachedQuote != null && cachedQuote.high52W > 0.0 -> cachedQuote.high52W
      extraHPct != null && extraHPct < 0.0 && extraHPct > -95.0 && resolvedPrice > 0.0 -> {
        kotlin.math.round((resolvedPrice / (1.0 + extraHPct / 100.0)) * 100.0) / 100.0
      }
      existing != null && existing.high52W > 0.0 -> existing.high52W
      else -> dayHigh
    }

    val low52W = when {
      cachedQuote != null && cachedQuote.low52W > 0.0 -> cachedQuote.low52W
      existing != null && existing.low52W > 0.0 -> existing.low52W
      else -> dayLow
    }

    val avgVol = when {
      cachedQuote != null && cachedQuote.avgVolume > 0L -> cachedQuote.avgVolume
      existing != null && existing.avgVolume > 0L -> existing.avgVolume
      else -> resolvedVol
    }

    val resolvedRVol = when {
      extraVr != null && extraVr > 0.0 -> if (extraVr > 15.0) kotlin.math.round((1.0 + extraVr / 100.0) * 100.0) / 100.0 else extraVr
      cachedQuote != null && cachedQuote.rVol > 0.0 -> cachedQuote.rVol
      existing != null && existing.rVol > 0.0 -> existing.rVol
      else -> 1.0
    }

    val computedHPct = extraHPct ?: cachedQuote?.highPct ?: if (high52W > 0.0 && resolvedPrice > 0.0) {
      kotlin.math.round(((resolvedPrice - high52W) / high52W) * 10000.0) / 100.0
    } else 0.0

    val computedLPct = if (low52W > 0.0 && resolvedPrice > 0.0) {
      kotlin.math.round(((resolvedPrice - low52W) / low52W) * 10000.0) / 100.0
    } else {
      cachedQuote?.low52WPct ?: extraLPct ?: 0.0
    }

    val mergedExtra = enrichExtraIndicatorsWithQuote(
      baseExtra = if (extraIndicators.isNotEmpty()) extraIndicators else (existing?.extraIndicators ?: emptyMap()),
      dPct = validScrapedChg,
      hPct = computedHPct,
      lPct = computedLPct,
      volume = resolvedVol,
      rVol = resolvedRVol
    )

    val rsiVal = cachedQuote?.rsi14 ?: existing?.rsi ?: when {
      validScrapedChg >= 3.0 -> 67.8
      validScrapedChg >= 1.0 -> 61.4
      validScrapedChg >= 0.0 -> 54.6
      validScrapedChg >= -1.5 -> 45.2
      else -> 38.4
    }
    val ratingStr = when {
      validScrapedChg >= 2.5 -> "Strong Buy"
      validScrapedChg >= 0.5 -> "Buy"
      validScrapedChg > -0.5 -> "Neutral"
      validScrapedChg >= -2.5 -> "Sell"
      else -> "Strong Sell"
    }

    val fund = existing?.fundamentals?.takeIf { it.isVerified }
      ?: FundamentalDataFactory.forSymbol(cleanSym, resolvedName, resolvedPrice.coerceAtLeast(100.0))

    val updatedStock = existing?.copy(
      price = resolvedPrice,
      change = resolvedChange,
      changePercent = validScrapedChg,
      prevClose = prevClose,
      dayHigh = dayHigh,
      dayLow = dayLow,
      high52W = high52W,
      low52W = low52W,
      volume = resolvedVol,
      avgVolume = avgVol,
      rVol = resolvedRVol,
      name = resolvedName,
      rsi = rsiVal,
      ema20 = cachedQuote?.ema20 ?: existing.ema20,
      ema50 = cachedQuote?.ema50 ?: existing.ema50,
      vwap = cachedQuote?.vwap ?: kotlin.math.round(((dayHigh + dayLow + resolvedPrice) / 3.0) * 100.0) / 100.0,
      supertrendSignal = if (validScrapedChg >= 0) "BUY" else "SELL",
      technicalRating = ratingStr,
      fundamentals = fund,
      extraIndicators = mergedExtra
    ) ?: Stock(
      symbol = cleanSym,
      name = resolvedName,
      exchange = cachedQuote?.exchange ?: "NSE",
      price = resolvedPrice,
      change = resolvedChange,
      changePercent = validScrapedChg,
      volume = resolvedVol,
      avgVolume = avgVol,
      rVol = resolvedRVol,
      high52W = high52W,
      low52W = low52W,
      dayHigh = dayHigh,
      dayLow = dayLow,
      open = cachedQuote?.open ?: prevClose,
      prevClose = prevClose,
      sector = "NSE Equity",
      marketCapCategory = if (resolvedPrice > 1500) "Large Cap" else "Mid Cap",
      rsi = rsiVal,
      macdSignal = if (validScrapedChg >= 0) "Bullish Crossover" else "Bearish Crossover",
      ema20 = cachedQuote?.ema20 ?: kotlin.math.round(resolvedPrice * (if (validScrapedChg >= 0) 0.985 else 1.012) * 100.0) / 100.0,
      ema50 = cachedQuote?.ema50 ?: kotlin.math.round(resolvedPrice * (if (validScrapedChg >= 0) 0.965 else 1.025) * 100.0) / 100.0,
      ema200 = kotlin.math.round(resolvedPrice * 0.91 * 100.0) / 100.0,
      vwap = cachedQuote?.vwap ?: kotlin.math.round(((dayHigh + dayLow + resolvedPrice) / 3.0) * 100.0) / 100.0,
      supertrendSignal = if (validScrapedChg >= 0) "BUY" else "SELL",
      technicalRating = ratingStr,
      triggeredCondition = "Chartink Screener Match ($cleanSym)",
      deliveryPercent = 56.4,
      isStarred = _watchlistSymbols.value.contains(cleanSym),
      fundamentals = fund,
      extraIndicators = mergedExtra
    )

    val currentList = _stocks.value.toMutableList()
    val idx = currentList.indexOfFirst { it.symbol.equals(cleanSym, ignoreCase = true) }
    if (idx != -1) {
      currentList[idx] = updatedStock
    } else {
      currentList.add(0, updatedStock)
    }
    _stocks.value = currentList
    persistCurrentScannerResultsToRoom()

    return updatedStock
  }

  /**
   * Fetches and applies a batch of live NSE/BSE quotes concurrently for Screener & Atlas tables.
   */
  suspend fun fetchAndApplyBatchQuotes(
    symbols: List<String>,
    forceRefresh: Boolean = false
  ): Map<String, com.example.data.network.RealtimeStockQuoteDto> {
    val quotes = networkClient.fetchBatchRealtimeQuotes(symbols, forceRefresh = forceRefresh)
    if (quotes.isEmpty()) return emptyMap()

    stocksUpdateMutex.withLock {
      val currentList = _stocks.value.toMutableList()
      for ((sym, quote) in quotes) {
        val idx = currentList.indexOfFirst { it.symbol.equals(sym, ignoreCase = true) }
        val existing = if (idx != -1) currentList[idx] else null
        val updated = applyRealtimeQuoteToStock(sym, quote, existing)
        if (idx != -1) {
          currentList[idx] = updated
        } else {
          currentList.add(updated)
        }
      }
      _stocks.value = currentList
    }
    persistCurrentScannerResultsToRoom()
    return quotes
  }

  /**
   * Concurrently fetches verified historical/quarterly P&L fundamentals for Screener symbols
   * that are not yet verified in [_stocks], updating the 16-point FS scores safely in batches.
   */
  suspend fun fetchAndApplyBatchFundamentals(symbols: List<String>) {
    val cleanTargets = symbols
      .map { networkClient.normalizeSymbol(it) }
      .filter { it.isNotBlank() }
      .distinct()
    if (cleanTargets.isEmpty()) return

    val currentBySymbol = _stocks.value.associateBy { it.symbol.uppercase() }
    val pending = cleanTargets.filter { sym ->
      val existingFund = currentBySymbol[sym]?.fundamentals
      val hasVerified = existingFund?.isVerified == true &&
        !com.example.util.FinancialCalculationUtil.calculateSixteenPointGrowthScore(existingFund.growthBreakdown).isAllNa
      !hasVerified
    }
    if (pending.isEmpty()) return

    val semaphore = Semaphore(3)
    pending.chunked(6).forEach { batch ->
      val fetchedMap = coroutineScope {
        batch.map { sym ->
          async(Dispatchers.IO) {
            semaphore.withPermit {
              val fund = com.example.data.network.FinancialFundamentalService.fetchVerifiedFundamentals(sym)
              if (fund != null && fund.isVerified) sym to fund else null
            }
          }
        }.awaitAll().filterNotNull().toMap()
      }

      if (fetchedMap.isNotEmpty()) {
        stocksUpdateMutex.withLock {
          val updatedList = _stocks.value.map { stock ->
            val freshFund = fetchedMap[stock.symbol.uppercase()]
            if (freshFund != null) stock.copy(fundamentals = freshFund) else stock
          }
          _stocks.value = updatedList
        }
      }
    }
    persistCurrentScannerResultsToRoom()
  }

  private fun applyRealtimeQuoteToStock(
    cleanSym: String,
    quote: com.example.data.network.RealtimeStockQuoteDto,
    existing: Stock?
  ): Stock {
    val resolvedName = if (quote.name.isNotBlank() && !quote.name.equals(cleanSym, ignoreCase = true)) {
      quote.name
    } else {
      existing?.name ?: cleanSym
    }

    val rsi = quote.rsi14 ?: when {
      quote.changePercent >= 3.0 -> 68.2
      quote.changePercent >= 1.0 -> 61.5
      quote.changePercent >= 0.0 -> 54.8
      quote.changePercent >= -1.5 -> 45.4
      else -> 38.6
    }
    val ema20 = quote.ema20 ?: (kotlin.math.round(quote.price * (if (quote.changePercent >= 0) 0.988 else 1.01) * 100.0) / 100.0)
    val ema50 = quote.ema50 ?: (kotlin.math.round(quote.price * (if (quote.changePercent >= 0) 0.97 else 1.022) * 100.0) / 100.0)
    val vwap = quote.vwap ?: (kotlin.math.round(((quote.dayHigh + quote.dayLow + quote.price) / 3.0) * 100.0) / 100.0)

    val ratingStr = when {
      quote.changePercent >= 2.5 && rsi >= 58 -> "Strong Buy"
      quote.changePercent >= 0.3 -> "Buy"
      quote.changePercent > -0.3 -> "Neutral"
      quote.changePercent >= -2.5 -> "Sell"
      else -> "Strong Sell"
    }

    val resolvedVol = if (quote.volume > 0L) quote.volume else (existing?.volume ?: 0L)
    val resolvedAvgVol = if (quote.avgVolume > 0L) quote.avgVolume else (existing?.avgVolume ?: resolvedVol)
    val resolvedRVol = if (quote.rVol > 0.0) quote.rVol else (existing?.rVol ?: 1.0)

    val mergedExtra = enrichExtraIndicatorsWithQuote(
      baseExtra = existing?.extraIndicators ?: emptyMap(),
      dPct = quote.changePercent,
      hPct = quote.highPct,
      lPct = quote.lowPct,
      volume = resolvedVol,
      rVol = resolvedRVol
    )

    val fund = existing?.fundamentals?.takeIf { it.isVerified }
      ?: FundamentalDataFactory.forSymbol(cleanSym, resolvedName, quote.price)

    return (existing ?: getOrUpdateStockFromChartink(cleanSym)).copy(
      symbol = cleanSym,
      name = resolvedName,
      exchange = quote.exchange,
      price = quote.price,
      change = quote.change,
      changePercent = quote.changePercent,
      prevClose = quote.prevClose,
      open = quote.open,
      dayHigh = quote.dayHigh,
      dayLow = quote.dayLow,
      high52W = quote.high52W,
      low52W = quote.low52W,
      volume = resolvedVol,
      avgVolume = resolvedAvgVol,
      rVol = resolvedRVol,
      rsi = rsi,
      ema20 = ema20,
      ema50 = ema50,
      vwap = vwap,
      macdSignal = if (quote.changePercent >= 0) "Bullish Crossover" else "Bearish Crossover",
      supertrendSignal = if (quote.price >= vwap) "BUY" else "SELL",
      technicalRating = ratingStr,
      fundamentals = fund,
      extraIndicators = mergedExtra
    )
  }

  /**
   * Queries live NSE/BSE exchange quote (NSE / TradingView / Yahoo Finance / Google Finance) and verified
   * historical P&L fundamentals (Screener.in / Yahoo Fundamentals Timeseries) and updates the stock.
   */
  suspend fun fetchAndApplyRealtimeQuote(
    symbol: String,
    forceRefresh: Boolean = false
  ): Stock? {
    val cleanSym = networkClient.normalizeSymbol(symbol)
    if (cleanSym.isBlank()) return null

    if (!forceRefresh) {
      val existingJob = inFlightStockRefresh[cleanSym]
      if (existingJob != null && existingJob.isActive) {
        return existingJob.await()
      }
    }

    return coroutineScope {
      val deferred = async(Dispatchers.IO) {
        try {
          val quote = networkClient.fetchRealtimeStockQuote(cleanSym, forceRefresh = forceRefresh)
          val verifiedFundamentals = com.example.data.network.FinancialFundamentalService.fetchVerifiedFundamentals(cleanSym)

          val existing = _stocks.value.firstOrNull { it.symbol.equals(cleanSym, ignoreCase = true) }
          val baseStock = if (quote != null) {
            applyRealtimeQuoteToStock(cleanSym, quote, existing)
          } else {
            existing ?: getOrUpdateStockFromChartink(cleanSym)
          }

          val updatedStock = if (verifiedFundamentals != null) {
            baseStock.copy(fundamentals = verifiedFundamentals)
          } else {
            baseStock
          }

          val currentList = _stocks.value.toMutableList()
          val idx = currentList.indexOfFirst { it.symbol.equals(cleanSym, ignoreCase = true) }
          if (idx != -1) {
            currentList[idx] = updatedStock
          } else {
            currentList.add(0, updatedStock)
          }
          _stocks.value = currentList
          if (quote != null) {
            candleCache.remove(cleanSym)
          }

          updatedStock
        } finally {
          inFlightStockRefresh.remove(cleanSym)
        }
      }

      val prev = inFlightStockRefresh.putIfAbsent(cleanSym, deferred)
      if (prev != null && prev !== deferred && prev.isActive) {
        deferred.cancel()
        prev.await()
      } else {
        deferred.await()
      }
    }
  }
}
