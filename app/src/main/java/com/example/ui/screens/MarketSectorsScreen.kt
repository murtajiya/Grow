package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.util.WebViewStabilityHelper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.repository.MarketRepository
import com.example.domain.indicator.ExchangeDeduplicator
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketIndex
import com.example.ui.components.Formatters
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.sqrt

private enum class TreemapSizingMode(val label: String) {
    WEIGHT("Weight / Turnover"),
    EQUAL("Equal Tiles")
}

private data class SectorDefinition(
    val name: String,
    val shortLabel: String,
    val constituentTickers: Set<String>,
    val sectorKeywords: List<String>
)

private data class SectorScreenerMatchRow(
    val stock: IntradayStock,
    val fromGrowScreener: Boolean,
    val growScreenerLabel: String,
    val atlasWidgets: List<String>
) {
    val fromAtlas: Boolean get() = atlasWidgets.isNotEmpty()
}

private data class SectorTreemapTile(
    val definition: SectorDefinition,
    val name: String,
    val shortLabel: String,
    val liveIndex: MarketIndex?,
    val changePercent: Double?,
    val weightValue: Double,
    val turnoverCr: Double,
    val marketCapCr: Double
)

private val NseSectorDefinitions = listOf(
    SectorDefinition(
        name = "NIFTY BANK",
        shortLabel = "BANK",
        constituentTickers = setOf(
            "HDFCBANK", "ICICIBANK", "SBIN", "KOTAKBANK", "AXISBANK", "INDUSINDBK",
            "AUBANK", "BANDHANBNK", "BANKBARODA", "FEDERALBNK", "IDFCFIRSTB", "PNB",
            "CANBK", "UNIONBANK", "INDIANB", "YESBANK", "RBLBANK", "KARURVYSYA", "CUB"
        ),
        sectorKeywords = listOf("bank")
    ),
    SectorDefinition(
        name = "NIFTY IT",
        shortLabel = "IT",
        constituentTickers = setOf(
            "TCS", "INFY", "HCLTECH", "WIPRO", "TECHM", "LTIM", "PERSISTENT",
            "COFORGE", "MPHASIS", "LTTS", "KPITTECH", "TATAELXSI", "OFSS", "SONATSOFTW", "CYIENT", "BSOFT", "ZENSARTECH"
        ),
        sectorKeywords = listOf("information technology", "it services", "software", "computer")
    ),
    SectorDefinition(
        name = "NIFTY FIN SERVICE",
        shortLabel = "FIN SERV",
        constituentTickers = setOf(
            "HDFCBANK", "ICICIBANK", "SBIN", "BAJFINANCE", "KOTAKBANK", "AXISBANK",
            "BAJAJFINSV", "SBILIFE", "HDFCLIFE", "SHRIRAMFIN", "CHOLAFIN", "PFC", "RECLTD", "JIOFIN",
            "MUTHOOTFIN", "SBICARD", "ICICIGI", "ICICIPRULI", "LICHSGFIN", "MANAPPURAM", "M&MFIN", "BSE", "CDSL", "MCX", "ANGELONE"
        ),
        sectorKeywords = listOf("financial", "finance", "nbfc", "insurance", "capital market", "broking")
    ),
    SectorDefinition(
        name = "NIFTY AUTO",
        shortLabel = "AUTO",
        constituentTickers = setOf(
            "M&M", "MARUTI", "TATAMOTORS", "BAJAJ-AUTO", "EICHERMOT", "TVSMOTOR",
            "HEROMOTOCO", "BHARATFORG", "ASHOKLEY", "MOTHERSON", "BALKRISIND", "BOSCHLTD", "MRF", "EXIDEIND", "TIINDIA",
            "SONACOMS", "APOLLOTYRE", "CEATLTD", "ESCORTS", "UNOMINDA", "ENDURANCE", "SUPRAJIT"
        ),
        sectorKeywords = listOf("auto", "automobile", "tyre")
    ),
    SectorDefinition(
        name = "NIFTY FMCG",
        shortLabel = "FMCG",
        constituentTickers = setOf(
            "ITC", "HINDUNILVR", "NESTLEIND", "BRITANNIA", "TATACONSUM", "VBL",
            "GODREJCP", "DABUR", "MARICO", "COLPAL", "UBL", "UNITDSPR", "PGHH", "RADICO", "EMAMILTD",
            "PATANJALI", "JYOTHYLAB", "BIKAJI", "HATSUN"
        ),
        sectorKeywords = listOf("fmcg", "consumer", "food", "beverage", "personal care")
    ),
    SectorDefinition(
        name = "NIFTY PHARMA",
        shortLabel = "PHARMA",
        constituentTickers = setOf(
            "SUNPHARMA", "CIPLA", "DRREDDY", "DIVISLAB", "LUPIN", "AUROPHARMA",
            "TORNTPHARM", "ALKEM", "ZYDUSLIFE", "BIOCON", "GLENMARK", "LAURUSLABS", "IPCALAB", "GRANULES", "ABBOTINDIA",
            "GLAND", "NATCOPHARM", "AJANTPHARM", "JBCHEPHARM", "MANKIND", "SYNGENE"
        ),
        sectorKeywords = listOf("pharma", "healthcare", "drug", "biotech")
    ),
    SectorDefinition(
        name = "NIFTY METAL",
        shortLabel = "METAL",
        constituentTickers = setOf(
            "TATASTEEL", "HINDALCO", "JSWSTEEL", "VEDL", "JINDALSTEL", "NMDC",
            "SAIL", "NATIONALUM", "ADANIENT", "APLAPOLLO", "HINDZINC", "JSL", "RATNAMANI", "WELCORP",
            "HINDCOPPER", "MOIL", "GRAVITA"
        ),
        sectorKeywords = listOf("metal", "steel", "mining", "aluminium", "copper", "zinc")
    ),
    SectorDefinition(
        name = "NIFTY ENERGY",
        shortLabel = "ENERGY",
        constituentTickers = setOf(
            "RELIANCE", "NTPC", "ONGC", "POWERGRID", "COALINDIA", "BPCL", "IOC",
            "TATAPOWER", "ADANIGREEN", "ADANIENSOL", "GAIL", "JSWENERGY", "NHPC", "TORNTPOWER",
            "SJVN", "CESC", "SUZLON", "INOXWIND", "IREDA"
        ),
        sectorKeywords = listOf("energy", "power", "utilities")
    ),
    SectorDefinition(
        name = "NIFTY OIL & GAS",
        shortLabel = "OIL & GAS",
        constituentTickers = setOf(
            "RELIANCE", "ONGC", "IOC", "BPCL", "GAIL", "HINDPETRO", "PETRONET",
            "IGL", "MGL", "GUJGASLTD", "ATGL", "OIL", "GSPL", "CASTROLIND", "AEGISLOG", "MRPL", "CHENNPETRO"
        ),
        sectorKeywords = listOf("oil", "gas", "petroleum", "refiner")
    ),
    SectorDefinition(
        name = "NIFTY PSU BANK",
        shortLabel = "PSU BANK",
        constituentTickers = setOf(
            "SBIN", "BANKBARODA", "PNB", "CANBK", "UNIONBANK", "INDIANB",
            "IOB", "BANKINDIA", "MAHABANK", "UCOBANK", "CENTRALBK", "PSB"
        ),
        sectorKeywords = listOf("psu bank", "public sector bank")
    ),
    SectorDefinition(
        name = "NIFTY REALTY",
        shortLabel = "REALTY",
        constituentTickers = setOf(
            "DLF", "LODHA", "GODREJPROP", "OBEROIRLTY", "PRESTIGE", "PHOENIXLTD",
            "BRIGADE", "SOBHA", "MAHLIFE", "RAYMOND", "NBCC", "SIGNATURE", "ANANTRAJ"
        ),
        sectorKeywords = listOf("realty", "real estate", "housing")
    ),
    SectorDefinition(
        name = "NIFTY MEDIA",
        shortLabel = "MEDIA",
        constituentTickers = setOf(
            "ZEEL", "SUNTV", "PVRINOX", "NETWORK18", "NAZARA", "SAREGAMA",
            "TIPSINDLTD", "DBCORP", "HATHWAY", "DISHTV", "TV18BRDCST", "NDTV"
        ),
        sectorKeywords = listOf("media", "entertainment", "broadcast")
    )
)

private fun stockBelongsToSector(stock: IntradayStock, def: SectorDefinition): Boolean {
    val ticker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, stock.metadata.symbol)
    if (ticker in def.constituentTickers) return true
    val sectorLower = stock.metadata.sector.trim().lowercase(Locale.US)
    if (sectorLower.isEmpty()) return false
    if (def.name == "NIFTY PSU BANK") {
        return def.sectorKeywords.any { sectorLower.contains(it) }
    }
    return def.sectorKeywords.any { kw -> sectorLower.contains(kw) }
}

private fun buildSectorTiles(
    liveIndexMap: Map<String, MarketIndex>,
    allStocks: List<IntradayStock>
): List<SectorTreemapTile> {
    val stockByTicker = HashMap<String, IntradayStock>(allStocks.size)
    for (s in allStocks) {
        val t = s.metadata.ticker.trim().uppercase(Locale.US)
        if (t.isNotEmpty() && t !in stockByTicker) {
            stockByTicker[t] = s
        }
    }

    return NseSectorDefinitions.map { def ->
        val directConstituents = def.constituentTickers.mapNotNull { stockByTicker[it] }
        val constituents = if (directConstituents.size >= 4) {
            directConstituents
        } else {
            val existingSet = directConstituents.mapTo(HashSet()) { it.metadata.symbol }
            val extra = allStocks.asSequence()
                .filter { stock ->
                    stock.metadata.symbol !in existingSet && stockBelongsToSector(stock, def)
                }
                .sortedByDescending { it.metadata.marketCapCr }
                .take(12 - directConstituents.size)
                .toList()
            directConstituents + extra
        }

        val liveIndex = liveIndexMap[def.name]
        val totalMcapCr = constituents.sumOf { it.metadata.marketCapCr.toDouble().coerceAtLeast(0.0) }
        val totalTurnoverCr = constituents.sumOf { stock ->
            val v = (stock.lastPrice * stock.volume.toDouble()) / 1e7
            if (v.isFinite() && v > 0.0) v else 0.0
        }

        // Fallback % change derived strictly from live constituent market-cap-weighted intraday moves
        // ONLY if the exchange sectoral index quote is temporarily unavailable.
        val constituentWeightedPct = if (constituents.isNotEmpty()) {
            val weightSum = constituents.sumOf { it.metadata.marketCapCr.toDouble().coerceAtLeast(1.0) }
            if (weightSum > 0.0) {
                constituents.sumOf { it.changePercent * it.metadata.marketCapCr.toDouble().coerceAtLeast(1.0) } / weightSum
            } else {
                constituents.map { it.changePercent }.average()
            }
        } else {
            null
        }

        val effectivePct = liveIndex?.changePercent ?: constituentWeightedPct
        val rawMetric = when {
            totalTurnoverCr > 0.0 -> totalTurnoverCr
            totalMcapCr > 0.0 -> totalMcapCr / 100.0
            else -> 1.0
        }
        val effectiveWeight = sqrt(rawMetric).coerceAtLeast(1.0)

        SectorTreemapTile(
            definition = def,
            name = def.name,
            shortLabel = def.shortLabel,
            liveIndex = liveIndex,
            changePercent = effectivePct,
            weightValue = effectiveWeight,
            turnoverCr = totalTurnoverCr,
            marketCapCr = totalMcapCr
        )
    }
}

private fun buildSectorScreenerMatches(
    sectorDef: SectorDefinition,
    allStocks: List<IntradayStock>,
    growScreenerStocks: List<IntradayStock>,
    activeScreenerName: String,
    atlasWidgetsBySymbol: Map<String, Set<String>>
): List<SectorScreenerMatchRow> {
    val mergedByTicker = LinkedHashMap<String, SectorScreenerMatchRow>()
    val cleanGrowLabel = activeScreenerName.trim().take(18).ifEmpty { "Grow" }

    // 1. Active Grow Screener matches belonging to this sector
    for (stock in growScreenerStocks) {
        if (!stockBelongsToSector(stock, sectorDef)) continue
        val normTicker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, stock.metadata.symbol)
        if (normTicker.isEmpty()) continue
        val atlasWidgets = (atlasWidgetsBySymbol[normTicker]
            ?: atlasWidgetsBySymbol[stock.metadata.ticker.uppercase(Locale.US)]
            ?: emptySet()).toList()
        mergedByTicker[normTicker] = SectorScreenerMatchRow(
            stock = stock,
            fromGrowScreener = true,
            growScreenerLabel = cleanGrowLabel,
            atlasWidgets = atlasWidgets
        )
    }

    // 2. Live Chartink Atlas Dashboard feed matches belonging to this sector
    if (atlasWidgetsBySymbol.isNotEmpty() && allStocks.isNotEmpty()) {
        val stockByNormTicker = HashMap<String, IntradayStock>(allStocks.size)
        for (stock in allStocks) {
            val norm = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, stock.metadata.symbol)
            if (norm.isNotEmpty() && norm !in stockByNormTicker) {
                stockByNormTicker[norm] = stock
            }
        }
        for ((atlasTickerRaw, widgets) in atlasWidgetsBySymbol) {
            val norm = ExchangeDeduplicator.normalizeTicker(atlasTickerRaw, atlasTickerRaw)
            if (norm.isEmpty()) continue
            val existing = mergedByTicker[norm]
            if (existing != null) {
                if (existing.atlasWidgets.isEmpty() && widgets.isNotEmpty()) {
                    mergedByTicker[norm] = existing.copy(atlasWidgets = widgets.toList())
                }
                continue
            }
            val stock = stockByNormTicker[norm] ?: continue
            if (!stockBelongsToSector(stock, sectorDef)) continue
            mergedByTicker[norm] = SectorScreenerMatchRow(
                stock = stock,
                fromGrowScreener = false,
                growScreenerLabel = cleanGrowLabel,
                atlasWidgets = widgets.toList()
            )
        }
    }

    return mergedByTicker.values.sortedWith(
        compareByDescending<SectorScreenerMatchRow> { it.fromGrowScreener && it.fromAtlas }
            .thenByDescending { it.fromAtlas }
            .thenByDescending { it.stock.changePercent }
    )
}

@Composable
fun MarketSectorsScreen(
    marketRepository: MarketRepository,
    allStocks: List<IntradayStock>,
    isDarkTheme: Boolean,
    onStockClick: (String) -> Unit,
    growScreenerStocks: List<IntradayStock> = emptyList(),
    activeScreenerName: String = "Grow",
    atlasWidgetsBySymbol: Map<String, Set<String>> = emptyMap(),
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val scope = rememberCoroutineScope()
    var liveSectorMap by remember { mutableStateOf<Map<String, MarketIndex>>(emptyMap()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var sizingMode by rememberSaveable { mutableStateOf(TreemapSizingMode.WEIGHT) }
    var selectedSectorName by rememberSaveable { mutableStateOf("NIFTY BANK") }
    var lastUpdatedMillis by remember { mutableStateOf(0L) }

    fun refreshSectors() {
        if (isRefreshing) return
        scope.launch {
            isRefreshing = true
            try {
                val fetched = marketRepository.fetchNseSectoralIndices()
                if (fetched.isNotEmpty()) {
                    liveSectorMap = fetched
                    lastUpdatedMillis = System.currentTimeMillis()
                }
            } finally {
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshSectors()
    }

    val tiles = remember(liveSectorMap, allStocks) {
        buildSectorTiles(liveSectorMap, allStocks)
    }

    val selectedTile = remember(tiles, selectedSectorName) {
        tiles.firstOrNull { it.name == selectedSectorName } ?: tiles.firstOrNull()
    }

    val sectorScreenerMatches = remember(
        selectedTile,
        allStocks,
        growScreenerStocks,
        activeScreenerName,
        atlasWidgetsBySymbol
    ) {
        val tile = selectedTile ?: return@remember emptyList()
        buildSectorScreenerMatches(
            sectorDef = tile.definition,
            allStocks = allStocks,
            growScreenerStocks = growScreenerStocks,
            activeScreenerName = activeScreenerName,
            atlasWidgetsBySymbol = atlasWidgetsBySymbol
        )
    }

    val advancingCount = remember(tiles) { tiles.count { (it.changePercent ?: 0.0) > 0.0 } }
    val decliningCount = remember(tiles) { tiles.count { (it.changePercent ?: 0.0) < 0.0 } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("market_sectors_screen")
    ) {
        // Compact header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SpaceDashboard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
                Column {
                    Text(
                        text = "Market Sectors",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "NSE Sectoral Treemap • $advancingCount Up • $decliningCount Down",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isRefreshing) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .size(20.dp)
                        .padding(2.dp)
                )
            } else {
                IconButton(
                    onClick = { refreshSectors() },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("market_sectors_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh sectoral indices",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // Sizing toggle pills + live badge
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 1.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TreemapSizingMode.entries.forEach { mode ->
                    val active = sizingMode == mode
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (active) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else marketColors.cardBorder
                        ),
                        onClick = { sizingMode = mode },
                        modifier = Modifier.testTag(
                            if (mode == TreemapSizingMode.WEIGHT) "treemap_mode_weight" else "treemap_mode_equal"
                        )
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (active) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (lastUpdatedMillis > 0L) {
                Text(
                    text = "Live NSE",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = marketColors.gain
                )
            }
        }

        Spacer(modifier = Modifier.height(5.dp))

        // Compact Interactive D3.js Sector Treemap Heatmap (Sector Name + % Change only)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, marketColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .height(194.dp)
                .testTag("market_sectors_d3_treemap")
        ) {
            D3SectorTreemapWebView(
                tiles = tiles,
                sizingMode = sizingMode,
                selectedSectorName = selectedSectorName,
                isDarkTheme = isDarkTheme,
                onSelectSector = { name -> selectedSectorName = name },
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Selected Sector Summary + Screener-Matched Stocks (Grow Screener + Chartink Atlas Live)
        if (selectedTile != null) {
            SelectedSectorScreenerSection(
                tile = selectedTile,
                matches = sectorScreenerMatches,
                onStockClick = onStockClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun D3SectorTreemapWebView(
    tiles: List<SectorTreemapTile>,
    sizingMode: TreemapSizingMode,
    selectedSectorName: String,
    isDarkTheme: Boolean,
    onSelectSector: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val useNativeTreemap = remember { WebViewStabilityHelper.shouldAvoidHeavyExternalWebView() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }
    var rendererCrashed by remember { mutableStateOf(false) }

    if (useNativeTreemap || rendererCrashed) {
        NativeComposeSectorTreemap(
            tiles = tiles,
            sizingMode = sizingMode,
            selectedSectorName = selectedSectorName,
            onSelectSector = onSelectSector,
            modifier = modifier
        )
        return
    }

    val payloadJson = remember(tiles, sizingMode, selectedSectorName, isDarkTheme) {
        val arr = JSONArray()
        tiles.forEach { tile ->
            val obj = JSONObject()
            obj.put("name", tile.name)
            obj.put("shortLabel", tile.shortLabel)
            obj.put("value", if (sizingMode == TreemapSizingMode.EQUAL) 1.0 else tile.weightValue)
            obj.put("pct", tile.changePercent ?: JSONObject.NULL)
            arr.put(obj)
        }
        JSONObject()
            .put("items", arr)
            .put("selected", selectedSectorName)
            .put("dark", isDarkTheme)
            .toString()
    }

    LaunchedEffect(payloadJson, pageReady, webViewRef, rendererCrashed) {
        if (rendererCrashed) return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        if (!pageReady) return@LaunchedEffect
        val escaped = JSONObject.quote(payloadJson)
        runCatching {
            wv.evaluateJavascript("window.renderSectorTreemap && window.renderSectorTreemap($escaped);", null)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                runCatching { wv.removeJavascriptInterface("SectorTreemapBridge") }
                WebViewStabilityHelper.destroyWebViewSafely(wv, isRendererAlreadyDead = rendererCrashed)
            }
            webViewRef = null
        }
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching {
                        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true)
                    }
                }
                setBackgroundColor(if (isDarkTheme) AndroidColor.parseColor("#11161C") else AndroidColor.parseColor("#F5F7FA"))
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    cacheMode = WebSettings.LOAD_DEFAULT
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onSelectSector(name: String?) {
                            val clean = name?.trim().orEmpty()
                            if (clean.isNotEmpty()) {
                                mainHandler.post { onSelectSector(clean) }
                            }
                        }
                    },
                    "SectorTreemapBridge"
                )
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (rendererCrashed) return
                        pageReady = true
                        val escaped = JSONObject.quote(payloadJson)
                        runCatching {
                            view?.evaluateJavascript(
                                "window.renderSectorTreemap && window.renderSectorTreemap($escaped);",
                                null
                            )
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        Log.w(
                            "MarketSectorsScreen",
                            "Sector treemap WebView renderer gone (didCrash=${detail?.didCrash()}); recovering safely"
                        )
                        WebViewStabilityHelper.destroyWebViewSafely(view, isRendererAlreadyDead = true)
                        if (webViewRef === view) {
                            webViewRef = null
                        }
                        pageReady = false
                        rendererCrashed = true
                        return true
                    }
                }
                loadDataWithBaseURL(
                    "https://cdn.jsdelivr.net/",
                    D3_TREEMAP_HTML,
                    "text/html",
                    "UTF-8",
                    null
                )
                webViewRef = this
            }
        },
        update = { wv ->
            if (!rendererCrashed) {
                runCatching {
                    wv.setBackgroundColor(if (isDarkTheme) AndroidColor.parseColor("#11161C") else AndroidColor.parseColor("#F5F7FA"))
                }
            }
        },
        modifier = modifier
    )
}

@Composable
private fun NativeComposeSectorTreemap(
    tiles: List<SectorTreemapTile>,
    sizingMode: TreemapSizingMode,
    selectedSectorName: String,
    onSelectSector: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val rows = remember(tiles, sizingMode) {
        if (tiles.isEmpty()) {
            emptyList()
        } else {
            val ordered = if (sizingMode == TreemapSizingMode.EQUAL) {
                tiles
            } else {
                tiles.sortedByDescending { it.weightValue }
            }
            ordered.chunked(4)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        rows.forEach { rowTiles ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                rowTiles.forEach { tile ->
                    val pct = tile.changePercent
                    val isSelected = tile.name.equals(selectedSectorName, ignoreCase = true)
                    val tileBg = when {
                        pct == null -> MaterialTheme.colorScheme.surfaceVariant
                        pct >= 1.5 -> marketColors.gain.copy(alpha = 0.88f)
                        pct > 0.0 -> marketColors.gain.copy(alpha = 0.58f)
                        pct <= -1.5 -> marketColors.loss.copy(alpha = 0.88f)
                        pct < 0.0 -> marketColors.loss.copy(alpha = 0.58f)
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    val tileTextColor = if (pct != null && pct != 0.0) {
                        androidx.compose.ui.graphics.Color.White
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    val weight = if (sizingMode == TreemapSizingMode.EQUAL) {
                        1f
                    } else {
                        tile.weightValue.toFloat().coerceIn(0.6f, 3.0f)
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = tileBg,
                        border = if (isSelected) {
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            BorderStroke(0.5.dp, marketColors.cardBorder.copy(alpha = 0.4f))
                        },
                        modifier = Modifier
                            .weight(weight)
                            .fillMaxSize()
                            .clickable { onSelectSector(tile.name) }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 4.dp, vertical = 3.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = tile.shortLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                ),
                                color = tileTextColor,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Text(
                                text = pct?.let { String.format(java.util.Locale.US, "%+.2f%%", it) } ?: "—",
                                style = MaterialTheme.typography.labelSmall,
                                color = tileTextColor.copy(alpha = 0.92f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedSectorScreenerSection(
    tile: SectorTreemapTile,
    matches: List<SectorScreenerMatchRow>,
    onStockClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val pct = tile.changePercent
    val isGain = (pct ?: 0.0) >= 0.0
    val trendColor = if (pct == null) marketColors.subtleText else if (isGain) marketColors.gain else marketColors.loss
    val trendBg = if (pct == null) MaterialTheme.colorScheme.surfaceVariant else if (isGain) marketColors.gainContainer else marketColors.lossContainer
    val sectorDisplayName = tile.name.removePrefix("NIFTY ").trim().ifEmpty { tile.name }

    Column(
        modifier = modifier
            .padding(horizontal = 10.dp)
            .testTag("selected_sector_detail")
    ) {
        // Compact Selected Sector Header Card
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, marketColors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tile.name,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = tile.liveIndex?.dataSource ?: "Live NSE Sector",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tile.liveIndex?.price?.let { idxPrice ->
                        Text(
                            text = String.format(Locale.US, "%,.2f", idxPrice),
                            style = TabularPriceStyle.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.5.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = trendBg
                    ) {
                        val pctText = if (pct != null) {
                            val sign = if (pct >= 0.0) "+" else ""
                            String.format(Locale.US, "%s%.2f%%", sign, pct)
                        } else {
                            "—"
                        }
                        Text(
                            text = pctText,
                            style = TabularPriceStyle.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = trendColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Screener Stocks in $sectorDisplayName (${matches.size})",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Grow • Atlas",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = marketColors.subtleText
            )
        }

        if (matches.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 20.dp)
                    .testTag("sector_screener_empty_state")
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FilterListOff,
                        contentDescription = null,
                        tint = marketColors.subtleText.copy(alpha = 0.7f),
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "No screener matches in $sectorDisplayName yet",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Stocks in this sector matching your active Grow Screener or Chartink Atlas live feed will appear here automatically.",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(top = 2.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("sector_screener_stocks_list")
            ) {
                items(
                    items = matches,
                    key = { it.stock.metadata.symbol }
                ) { row ->
                    val stock = row.stock
                    val sGain = stock.changePercent >= 0.0
                    val sColor = if (sGain) marketColors.gain else marketColors.loss
                    val sBg = if (sGain) marketColors.gainContainer else marketColors.lossContainer
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.75.dp, marketColors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onStockClick(stock.metadata.symbol) }
                            .testTag("sector_screener_stock_${stock.metadata.ticker}")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text(
                                            text = stock.metadata.ticker,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                        if (row.fromGrowScreener) {
                                            SourceTagPill(
                                                label = "Grow",
                                                textColor = MaterialTheme.colorScheme.primary,
                                                bgColor = MaterialTheme.colorScheme.primaryContainer
                                            )
                                        }
                                        if (row.fromAtlas) {
                                            val atlasTag = row.atlasWidgets.firstOrNull()?.take(8)?.let { w ->
                                                "Atlas · $w"
                                            } ?: "Atlas"
                                            SourceTagPill(
                                                label = atlasTag,
                                                textColor = marketColors.signalAmber,
                                                bgColor = marketColors.signalAmberContainer
                                            )
                                        }
                                    }
                                    Text(
                                        text = stock.metadata.companyName,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = marketColors.subtleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = Formatters.formatInr(stock.lastPrice),
                                        style = TabularPriceStyle.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(5.dp),
                                        color = sBg
                                    ) {
                                        Text(
                                            text = Formatters.formatSignedPercent(stock.changePercent),
                                            style = TabularPriceStyle.copy(
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = sColor,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }

                            // Compact TS / FS / RS score row
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                SectorScoreBadge(
                                    label = "TS",
                                    score = stock.technicals.technicalScore
                                )
                                SectorScoreBadge(
                                    label = "FS",
                                    score = stock.fundamentalSummary.fundamentalScore
                                )
                                SectorScoreBadge(
                                    label = "RS",
                                    score = stock.returnSummary.returnScore
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceTagPill(
    label: String,
    textColor: androidx.compose.ui.graphics.Color,
    bgColor: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = bgColor
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            ),
            color = textColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun SectorScoreBadge(
    label: String,
    score: Int
) {
    val marketColors = LocalMarketColors.current
    val (fg, bg) = when {
        score >= 65 -> marketColors.gain to marketColors.gainContainer.copy(alpha = 0.7f)
        score <= 35 -> marketColors.loss to marketColors.lossContainer.copy(alpha = 0.7f)
        else -> marketColors.signalAmber to marketColors.signalAmberContainer.copy(alpha = 0.7f)
    }
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = bg
    ) {
        Text(
            text = "$label $score",
            style = TabularPriceStyle.copy(
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            ),
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

private const val D3_TREEMAP_HTML = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no" />
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; -webkit-tap-highlight-color: transparent; }
  html, body { width: 100%; height: 100%; overflow: hidden; font-family: -apple-system, Roboto, sans-serif; }
  #root { width: 100%; height: 100%; }
  svg { width: 100%; height: 100%; display: block; }
  .tile { cursor: pointer; transition: opacity 120ms ease; }
  .tile:active { opacity: 0.82; }
  .tile-label { fill: #FFFFFF; font-weight: 700; pointer-events: none; text-shadow: 0 1px 2px rgba(0,0,0,0.45); }
  .tile-pct { fill: #FFFFFF; font-weight: 800; pointer-events: none; text-shadow: 0 1px 2px rgba(0,0,0,0.45); }
</style>
<script src="https://cdn.jsdelivr.net/npm/d3@7/dist/d3.min.js" defer></script>
</head>
<body>
<div id="root"><svg id="treemap"></svg></div>
<script>
(function () {
  var lastPayload = null;

  function colorForPct(pct, dark) {
    if (pct === null || pct === undefined || isNaN(pct)) {
      return dark ? '#37474F' : '#607D8B';
    }
    var clamped = Math.max(-3.0, Math.min(3.0, pct));
    if (Math.abs(clamped) < 0.05) {
      return dark ? '#455A64' : '#546E7A';
    }
    if (clamped > 0) {
      var t = clamped / 3.0;
      if (t < 0.35) return '#2E7D32';
      if (t < 0.7) return '#1B7E43';
      return '#00695C';
    } else {
      var n = Math.abs(clamped) / 3.0;
      if (n < 0.35) return '#D32F2F';
      if (n < 0.7) return '#C62828';
      return '#8E0000';
    }
  }

  function layoutBinaryFallback(items, x0, y0, x1, y1) {
    if (!items.length) return [];
    if (items.length === 1) {
      return [{ data: items[0], x0: x0, y0: y0, x1: x1, y1: y1 }];
    }
    var sorted = items.slice().sort(function (a, b) { return (b.value || 1) - (a.value || 1); });
    var total = sorted.reduce(function (s, d) { return s + (d.value || 1); }, 0);
    var half = total / 2;
    var acc = 0, split = 1;
    for (var i = 0; i < sorted.length - 1; i++) {
      acc += (sorted[i].value || 1);
      split = i + 1;
      if (acc >= half) break;
    }
    var left = sorted.slice(0, split);
    var right = sorted.slice(split);
    var leftSum = left.reduce(function (s, d) { return s + (d.value || 1); }, 0);
    var ratio = total > 0 ? leftSum / total : 0.5;
    if ((x1 - x0) >= (y1 - y0)) {
      var midX = x0 + (x1 - x0) * ratio;
      return layoutBinaryFallback(left, x0, y0, midX, y1)
        .concat(layoutBinaryFallback(right, midX, y0, x1, y1));
    } else {
      var midY = y0 + (y1 - y0) * ratio;
      return layoutBinaryFallback(left, x0, y0, x1, midY)
        .concat(layoutBinaryFallback(right, x0, midY, x1, y1));
    }
  }

  function render(payload) {
    lastPayload = payload;
    var items = payload.items || [];
    var selected = payload.selected || '';
    var dark = !!payload.dark;

    document.body.style.background = dark ? '#11161C' : '#F5F7FA';
    var svg = document.getElementById('treemap');
    var rect = svg.getBoundingClientRect();
    var width = Math.max(260, Math.round(rect.width || window.innerWidth || 360));
    var height = Math.max(160, Math.round(rect.height || window.innerHeight || 194));
    svg.setAttribute('viewBox', '0 0 ' + width + ' ' + height);

    var leaves;
    if (window.d3 && typeof window.d3.treemap === 'function') {
      var root = window.d3.hierarchy({ name: 'NSE', children: items })
        .sum(function (d) { return Math.max(0.1, d.value || 1); })
        .sort(function (a, b) { return (b.value || 0) - (a.value || 0); });
      window.d3.treemap()
        .tile(window.d3.treemapSquarify)
        .size([width, height])
        .paddingOuter(2)
        .paddingInner(2)
        .round(true)(root);
      leaves = root.leaves();
    } else {
      leaves = layoutBinaryFallback(items, 2, 2, width - 2, height - 2).map(function (n) {
        return { data: n.data, x0: n.x0 + 1, y0: n.y0 + 1, x1: n.x1 - 1, y1: n.y1 - 1 };
      });
    }

    while (svg.firstChild) svg.removeChild(svg.firstChild);
    var NS = 'http://www.w3.org/2000/svg';

    leaves.forEach(function (leaf) {
      var d = leaf.data;
      var w = Math.max(1, leaf.x1 - leaf.x0);
      var h = Math.max(1, leaf.y1 - leaf.y0);
      var isSelected = d.name === selected;

      var g = document.createElementNS(NS, 'g');
      g.setAttribute('class', 'tile');
      g.setAttribute('transform', 'translate(' + leaf.x0 + ',' + leaf.y0 + ')');
      g.addEventListener('click', function () {
        if (window.SectorTreemapBridge && typeof window.SectorTreemapBridge.onSelectSector === 'function') {
          window.SectorTreemapBridge.onSelectSector(d.name);
        }
      });

      var r = document.createElementNS(NS, 'rect');
      r.setAttribute('width', w);
      r.setAttribute('height', h);
      r.setAttribute('rx', 5);
      r.setAttribute('ry', 5);
      r.setAttribute('fill', colorForPct(d.pct, dark));
      if (isSelected) {
        r.setAttribute('stroke', '#FFD54F');
        r.setAttribute('stroke-width', '2.2');
      } else {
        r.setAttribute('stroke', dark ? 'rgba(255,255,255,0.14)' : 'rgba(255,255,255,0.45)');
        r.setAttribute('stroke-width', '0.8');
      }
      g.appendChild(r);

      var cx = w / 2;
      var cy = h / 2;
      var minSide = Math.min(w, h);
      var titleSize = Math.max(8, Math.min(11.5, minSide * 0.19));
      var pctSize = Math.max(9, Math.min(13, minSide * 0.21));
      var gap = Math.max(4, Math.min(7, h * 0.12));

      var label = document.createElementNS(NS, 'text');
      label.setAttribute('class', 'tile-label');
      label.setAttribute('x', cx);
      label.setAttribute('y', cy - gap * 0.35);
      label.setAttribute('text-anchor', 'middle');
      label.setAttribute('font-size', titleSize + 'px');
      label.textContent = w < 78 ? d.shortLabel : d.name.replace('NIFTY ', '');
      g.appendChild(label);

      var pctText = document.createElementNS(NS, 'text');
      pctText.setAttribute('class', 'tile-pct');
      pctText.setAttribute('x', cx);
      pctText.setAttribute('y', cy + pctSize * 0.85);
      pctText.setAttribute('text-anchor', 'middle');
      pctText.setAttribute('font-size', pctSize + 'px');
      if (d.pct !== null && d.pct !== undefined && !isNaN(d.pct)) {
        var sign = d.pct >= 0 ? '+' : '';
        pctText.textContent = sign + Number(d.pct).toFixed(2) + '%';
      } else {
        pctText.textContent = '—';
      }
      g.appendChild(pctText);

      svg.appendChild(g);
    });
  }

  window.renderSectorTreemap = function (jsonStr) {
    try {
      var parsed = typeof jsonStr === 'string' ? JSON.parse(jsonStr) : jsonStr;
      render(parsed);
    } catch (e) {}
  };

  window.addEventListener('resize', function () {
    if (lastPayload) render(lastPayload);
  });

  window.addEventListener('load', function () {
    if (lastPayload) render(lastPayload);
  });
})();
</script>
</body>
</html>
"""
