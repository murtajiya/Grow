package com.example.domain.indicator

import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.StockDeepFinancialData
import com.example.ui.viewmodel.PortfolioHoldingUi
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

enum class PortfolioBenchmarkOption(
    val label: String,
    val indexDisplayName: String?,
    val yahooSymbol: String?
) {
    NIFTY_50("Nifty 50", "NIFTY 50", "^NSEI"),
    SENSEX("Sensex", "SENSEX", "^BSESN"),
    SECTOR_INDEX("Sector Index", null, null)
}

enum class PortfolioRiskLevel(val label: String) {
    LOW("Low"),
    MED("Med"),
    HIGH("High")
}

enum class ValuationDivergenceStatus(val label: String, val shortLabel: String) {
    FUND_STRONG_TREND_WEAK("Fund Strong / Trend Weak", "Fund↑/Tech↓"),
    LEADER("Leader", "Leader"),
    STRETCHED("Stretched", "Stretched"),
    TRAP("Trap", "Trap"),
    BALANCED("Balanced", "Balanced"),
    UNAVAILABLE("N/A", "N/A")
}

data class BenchmarkPeriodBar(
    val key: String,
    val label: String,
    val portfolioReturnPct: Double?,
    val benchmarkReturnPct: Double?,
    val excessReturnPct: Double?,
    val benchmarkLabel: String
)

data class SectorDriftItem(
    val sector: String,
    val portfolioWeightPct: Double,
    val benchmarkWeightPct: Double,
    val driftPct: Double
) {
    val isAlert: Boolean get() = abs(driftPct) > 5.0
}

data class StockLocalSwotBullets(
    val strengths: List<String>,
    val weaknesses: List<String>,
    val opportunities: List<String>,
    val threats: List<String>
)

data class StockValuationRow(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val sector: String,
    val mappedSectorIndexName: String?,
    val mappedSectorIndexSymbol: String?,
    val currentValue: Double,
    val weightPct: Double,
    val peRatio: Double?,
    val industryPe: Double?,
    val peGapPct: Double?,
    val peg: Double?,
    val rocePct: Double?,
    val qoqGrowthPct: Double?,
    val yoyGrowthPct: Double?,
    val vsSectorPct: Double?,
    val vsNiftyPct: Double?,
    val fsScore: Int,
    val tsScore: Int,
    val msScore: Int?,
    val rsScore: Int?,
    val ssScore: Int?,
    val stockBeta: Double?,
    val return1MPct: Double?,
    val return3MPct: Double?,
    val return1YPct: Double?,
    val status: ValuationDivergenceStatus,
    val localSwot: StockLocalSwotBullets,
    val masScore: Int? = null,
    val totalScore: Int? = null,
    val valuationIntelligence: ValuationIntelligence? = null,
    val sectorIntelligence: SectorIntelligence? = null,
    val stockRiskMetrics: StockRiskMetrics? = null,
    val peerIntelligence: PeerIntelligenceSummary? = null
) {
    fun toCompactAiSummaryJson(): String {
        val obj = JSONObject()
        obj.put("ticker", ticker)
        obj.put("sector", sector)
        peRatio?.let { obj.put("pe", round1(it)) }
        industryPe?.let { obj.put("indPe", round1(it)) }
        peGapPct?.let { obj.put("peGapPct", round1(it)) }
        peg?.let { obj.put("peg", round2(it)) }
        rocePct?.let { obj.put("rocePct", round1(it)) }
        qoqGrowthPct?.let { obj.put("qoqPct", round1(it)) }
        yoyGrowthPct?.let { obj.put("yoyPct", round1(it)) }
        vsSectorPct?.let { obj.put("vsSectorPct", round1(it)) }
        vsNiftyPct?.let { obj.put("vsNiftyPct", round1(it)) }
        obj.put("fs", fsScore)
        obj.put("ts", tsScore)
        msScore?.let { obj.put("ms", it) }
        rsScore?.let { obj.put("rs", it) }
        ssScore?.let { obj.put("ss", it) }
        stockBeta?.let { obj.put("beta", round2(it)) }
        obj.put("divergence", status.label)
        return obj.toString()
    }

    private fun round1(v: Double): Double = kotlin.math.round(v * 10.0) / 10.0
    private fun round2(v: Double): Double = kotlin.math.round(v * 100.0) / 100.0
}

enum class RelativeBenchmarkMode(val label: String) {
    VS_NIFTY_50("vs Nifty 50"),
    VS_SECTOR("vs Sector"),
    VS_INDUSTRY("vs Industry")
}

data class RelativePeriodReturns(
    val d1: Double? = null,
    val w1: Double? = null,
    val m1: Double? = null,
    val m3: Double? = null,
    val m6: Double? = null,
    val y1: Double? = null
)

data class RelativePerformanceRow(
    val symbol: String,
    val ticker: String,
    val sector: String,
    val weightPct: Double,
    val mappedSectorIndexName: String?,
    val sectorBenchmarkLabel: String,
    val verdictStatus: ValuationDivergenceStatus,
    val vsNifty: RelativePeriodReturns,
    val vsSector: RelativePeriodReturns,
    val vsIndustry: RelativePeriodReturns,
    val stockD1: Double?,
    val benchNiftyD1: Double?,
    val benchSectorD1: Double?,
    val benchIndustryD1: Double?
)

data class RelativePortfolioSummary(
    val vsNifty: RelativePeriodReturns = RelativePeriodReturns(),
    val vsSector: RelativePeriodReturns = RelativePeriodReturns(),
    val vsIndustry: RelativePeriodReturns = RelativePeriodReturns(),
    val benchNiftyD1: Double? = null,
    val benchSectorD1: Double? = null,
    val benchIndustryD1: Double? = null
)

data class PortfolioAnalyticsSnapshot(
    val selectedBenchmark: PortfolioBenchmarkOption = PortfolioBenchmarkOption.NIFTY_50,
    val benchmarkDisplayName: String = "Nifty 50",
    val benchmarkAvailable: Boolean = false,
    val totalValue: Double = 0.0,
    val weightedBeta: Double? = null,
    val betaCoverageCount: Int = 0,
    val totalHoldings: Int = 0,
    val weightedDrawdown52WPct: Double? = null,
    val weightedPe: Double? = null,
    val weightedIndustryPe: Double? = null,
    val weightedPeg: Double? = null,
    val weightedRocePct: Double? = null,
    val riskLevel: PortfolioRiskLevel = PortfolioRiskLevel.MED,
    val riskReason: String = "Insufficient history",
    val driftItems: List<SectorDriftItem> = emptyList(),
    val primaryDriftAlert: SectorDriftItem? = null,
    val periodBars: List<BenchmarkPeriodBar> = emptyList(),
    val valuationRows: List<StockValuationRow> = emptyList(),
    val relativePerformanceRows: List<RelativePerformanceRow> = emptyList(),
    val relativePortfolioSummary: RelativePortfolioSummary? = null,
    val rowsBySymbol: Map<String, StockValuationRow> = emptyMap(),
    val localSummaryLine1: String = "",
    val localSummaryLine2: String = "",
    val computedAtMillis: Long = 0L,
    val advancedRisk: PortfolioAdvancedRiskMetrics? = null,
    val riskFreeRatePct: Double = DEFAULT_RISK_FREE_RATE_PCT
)

object PortfolioAnalyticsEngine {

    /**
     * Approximate Nifty 50 sector weights (%) used strictly for local rebalancing drift alerts
     * (`|portfolioWeight - benchmarkWeight| > 5%`).
     */
    private val NIFTY_BENCHMARK_WEIGHTS: Map<String, Double> = mapOf(
        "FINANCIALS" to 34.0,
        "IT" to 13.5,
        "ENERGY" to 11.5,
        "FMCG" to 8.5,
        "AUTO" to 7.5,
        "PHARMA" to 4.5,
        "METALS" to 4.0,
        "INFRA" to 4.0,
        "TELECOM" to 3.5,
        "CONSUMER" to 3.0,
        "MEDIA" to 0.5,
        "REALTY" to 1.0,
        "CHEMICALS" to 1.5,
        "DEFENCE" to 1.0,
        "OTHER" to 2.0
    )

    private data class SectorIndexMapping(
        val bucketKey: String,
        val indexName: String?,
        val yahooSymbol: String?,
        val aliases: List<String> = emptyList()
    )

    private val NIFTY_50_ALIASES = listOf("^NSEI", "NIFTY 50", "NIFTY_50", "NIFTY50", "NSE:NIFTY")
    private val SENSEX_ALIASES = listOf("^BSESN", "SENSEX", "BSE SENSEX", "BSE:SENSEX")
    private val NIFTY_500_ALIASES = listOf("^CRSLDX", "NIFTY 500", "NIFTY_500", "NIFTY500", "CNX500", "NSE:CNX500")
    private val NIFTY_BANK_ALIASES = listOf("^NSEBANK", "NIFTY BANK", "NIFTY_BANK", "BANK NIFTY", "BANKNIFTY", "NSE:BANKNIFTY")
    private val NIFTY_FIN_SERVICE_ALIASES = listOf(
        "^CNXFIN", "^CNXFINANCE", "NIFTY_FIN_SERVICE", "NIFTY FIN SERVICE",
        "NIFTY FINANCIAL SERVICES", "NIFTY FINANCIAL SERVICES 25/50",
        "NIFTY FIN SERVICE 25/50", "NIFTY FINSRV25 50", "FINNIFTY",
        "NSE:CNXFINANCE", "NSE:FINNIFTY"
    )

    /**
     * Cache-only alias candidates checked in PortfolioViewModel with ZERO extra network calls.
     */
    val CACHE_ONLY_FALLBACK_INDEX_SYMBOLS: List<String> = listOf(
        "^CNXFIN", "NIFTY_FIN_SERVICE", "NIFTY FIN SERVICE", "NIFTY FINANCIAL SERVICES",
        "^NSEBANK", "NIFTY BANK",
        "^CRSLDX", "NIFTY 500"
    )

    private fun normalizeIndexLookupKey(raw: String): String =
        raw.uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "")

    private fun buildNormalizedBenchmarkMap(
        benchmarkCandlesBySymbol: Map<String, List<OhlcCandle>>
    ): Map<String, List<OhlcCandle>> {
        val normalized = HashMap<String, List<OhlcCandle>>(benchmarkCandlesBySymbol.size * 2)
        for ((k, v) in benchmarkCandlesBySymbol) {
            if (v.isEmpty()) continue
            val existingExact = normalized[k.uppercase(Locale.US)]
            if (existingExact == null || v.size > existingExact.size) {
                normalized[k.uppercase(Locale.US)] = v
            }
            val normKey = normalizeIndexLookupKey(k)
            val existingNorm = normalized[normKey]
            if (normKey.isNotEmpty() && (existingNorm == null || v.size > existingNorm.size)) {
                normalized[normKey] = v
            }
        }
        return normalized
    }

    private fun lookupIndexCandles(
        normalizedMap: Map<String, List<OhlcCandle>>,
        aliases: List<String>,
        minSize: Int = 2
    ): List<OhlcCandle> {
        for (alias in aliases) {
            val direct = normalizedMap[alias.uppercase(Locale.US)]
            if (direct != null && direct.size >= minSize) return direct
            val norm = normalizedMap[normalizeIndexLookupKey(alias)]
            if (norm != null && norm.size >= minSize) return norm
        }
        return emptyList()
    }

    private fun resolveSectorBenchmarkWithFallback(
        mapping: SectorIndexMapping,
        normalizedBenchMap: Map<String, List<OhlcCandle>>
    ): Pair<String, List<OhlcCandle>> {
        // 1. Try primary sectoral index with all supported aliases
        if (mapping.indexName != null && mapping.yahooSymbol != null) {
            val primaryAliases = buildList {
                add(mapping.yahooSymbol)
                add(mapping.indexName)
                addAll(mapping.aliases)
            }
            val primaryCandles = lookupIndexCandles(normalizedBenchMap, primaryAliases, minSize = 2)
            if (primaryCandles.isNotEmpty()) {
                return mapping.indexName to primaryCandles
            }
        }
        // 2. For financials (e.g., SHRIRAMFIN), fall back to NIFTY BANK before NIFTY 50
        if (mapping.bucketKey == "FINANCIALS") {
            val bankCandles = lookupIndexCandles(normalizedBenchMap, NIFTY_BANK_ALIASES, minSize = 2)
            if (bankCandles.isNotEmpty()) {
                return "Nifty Bank" to bankCandles
            }
        }
        // 3. For sectors without standalone NSE index (Transport, Services, etc.) or missing cache, try NIFTY 500
        val n500Candles = lookupIndexCandles(normalizedBenchMap, NIFTY_500_ALIASES, minSize = 2)
        if (n500Candles.isNotEmpty()) {
            return "Nifty 500" to n500Candles
        }
        // 4. Final fallback: NIFTY 50 (clearly labeled in sub-label, never silently blank N/A)
        val n50Candles = lookupIndexCandles(normalizedBenchMap, NIFTY_50_ALIASES, minSize = 2)
        return "Nifty 50" to n50Candles
    }

    private fun mapSectorToBucketAndIndex(rawSector: String?): SectorIndexMapping {
        val s = rawSector?.trim()?.uppercase(Locale.US).orEmpty()
        return when {
            s.contains("PSU BANK") -> SectorIndexMapping(
                "FINANCIALS", "Nifty PSU Bank", "^CNXPSUBANK",
                listOf("NIFTY PSU BANK", "NIFTY_PSU_BANK", "NSE:CNXPSUBANK")
            )
            s.contains("PRIVATE BANK") || s.contains("PVT BANK") -> SectorIndexMapping(
                "FINANCIALS", "Nifty Pvt Bank", "^NIFTYPVTBANK",
                listOf("NIFTY PRIVATE BANK", "NIFTY_PVT_BANK", "NSE:NIFTYPVTBANK")
            )
            s.contains("BANK") -> SectorIndexMapping(
                "FINANCIALS", "Nifty Bank", "^NSEBANK", NIFTY_BANK_ALIASES
            )
            s.contains("FINANC") || s.contains("NBFC") || s.contains("INSUR") || s.contains("BROKER") ->
                SectorIndexMapping(
                    "FINANCIALS", "Nifty Fin Service", "^CNXFIN", NIFTY_FIN_SERVICE_ALIASES
                )
            s.contains("IT") || s.contains("SOFTWAR") || s.contains("TECH") || s.contains("DIGITAL") ->
                SectorIndexMapping("IT", "Nifty IT", "^CNXIT", listOf("NIFTY IT", "CNXIT", "NSE:CNXIT"))
            s.contains("OIL") || s.contains("GAS") || s.contains("PETRO") ->
                SectorIndexMapping("ENERGY", "Nifty Oil & Gas", "^CNXOILGAS", listOf("NIFTY OIL & GAS", "NIFTY_OIL_AND_GAS"))
            s.contains("ENERGY") || s.contains("POWER") || s.contains("UTILIT") ->
                SectorIndexMapping("ENERGY", "Nifty Energy", "^CNXENERGY", listOf("NIFTY ENERGY", "CNXENERGY"))
            s.contains("FMCG") || s.contains("STAPLE") || s.contains("FOOD") || s.contains("BEVERAG") ->
                SectorIndexMapping("FMCG", "Nifty FMCG", "^CNXFMCG", listOf("NIFTY FMCG", "CNXFMCG"))
            s.contains("AUTO") || s.contains("VEHICLE") || s.contains("TYRE") ->
                SectorIndexMapping("AUTO", "Nifty Auto", "^CNXAUTO", listOf("NIFTY AUTO", "CNXAUTO"))
            s.contains("PHARMA") || s.contains("DRUG") ->
                SectorIndexMapping("PHARMA", "Nifty Pharma", "^CNXPHARMA", listOf("NIFTY PHARMA", "CNXPHARMA"))
            s.contains("HEALTH") || s.contains("HOSPITAL") || s.contains("DIAG") ->
                SectorIndexMapping("PHARMA", "Nifty Healthcare", "^CNXHEALTHCARE", listOf("NIFTY HEALTHCARE INDEX", "NIFTY HEALTHCARE"))
            s.contains("METAL") || s.contains("STEEL") || s.contains("MINING") || s.contains("ALUMIN") ->
                SectorIndexMapping("METALS", "Nifty Metal", "^CNXMETAL", listOf("NIFTY METAL", "CNXMETAL"))
            s.contains("REALTY") || s.contains("REAL ESTATE") ->
                SectorIndexMapping("REALTY", "Nifty Realty", "^CNXREALTY", listOf("NIFTY REALTY", "CNXREALTY"))
            s.contains("MEDIA") || s.contains("ENTERTAIN") ->
                SectorIndexMapping("MEDIA", "Nifty Media", "^CNXMEDIA", listOf("NIFTY MEDIA", "CNXMEDIA"))
            s.contains("DEFENC") || s.contains("DEFENS") || s.contains("AEROSP") ->
                SectorIndexMapping("DEFENCE", "Nifty Defence", "^CNXDEFENCE", listOf("NIFTY INDIA DEFENCE", "NIFTY DEFENCE"))
            s.contains("INFRA") || s.contains("CONSTR") || s.contains("CEMENT") || s.contains("CAPITAL GOOD") || s.contains("ENGINEER") ->
                SectorIndexMapping("INFRA", "Nifty Infra", "^CNXINFRA", listOf("NIFTY INFRA", "CNXINFRA"))
            s.contains("DURABL") || s.contains("APPLIANC") ->
                SectorIndexMapping("CONSUMER", "Nifty Cons Dur", "^CNXCONSRDURBL", listOf("NIFTY CONSUMER DURABLES"))
            s.contains("CONSUM") || s.contains("RETAIL") || s.contains("TEXTIL") ->
                SectorIndexMapping("CONSUMER", "Nifty Consump", "^CNXCONSUM", listOf("NIFTY INDIA CONSUMPTION"))
            s.contains("TRANSPORT") || s.contains("LOGISTIC") || s.contains("SHIPPING") || s.contains("CARGO") || s.contains("COURIER") ->
                SectorIndexMapping("INFRA", "Nifty 500", "^CRSLDX", NIFTY_500_ALIASES)
            s.contains("SERVICE") || s.contains("BPO") || s.contains("BPM") || s.contains("STAFFING") || s.contains("CONSULT") ->
                SectorIndexMapping("OTHER", "Nifty 500", "^CRSLDX", NIFTY_500_ALIASES)
            s.contains("TELECOM") || s.contains("COMM") ->
                SectorIndexMapping("TELECOM", "Nifty 500", "^CRSLDX", NIFTY_500_ALIASES)
            s.contains("CHEM") || s.contains("FERTIL") || s.contains("AGRO") ->
                SectorIndexMapping("CHEMICALS", "Nifty 500", "^CRSLDX", NIFTY_500_ALIASES)
            else -> SectorIndexMapping("OTHER", "Nifty 500", "^CRSLDX", NIFTY_500_ALIASES)
        }
    }

    fun sectorIndexYahooSymbolsForHoldings(holdings: List<PortfolioHoldingUi>): List<String> {
        val result = LinkedHashSet<String>()
        result.add("^NSEI")
        result.add("^BSESN")
        for (h in holdings) {
            val mapping = mapSectorToBucketAndIndex(h.stock?.metadata?.sector)
            mapping.yahooSymbol?.let { result.add(it) }
        }
        return result.toList()
    }

    fun compute(
        holdings: List<PortfolioHoldingUi>,
        universeStocks: List<IntradayStock>,
        candlesBySymbol: Map<String, List<OhlcCandle>>,
        benchmarkCandlesBySymbol: Map<String, List<OhlcCandle>>,
        deepDataBySymbol: Map<String, StockDeepFinancialData>,
        selectedBenchmark: PortfolioBenchmarkOption,
        nowMillis: Long = System.currentTimeMillis(),
        riskFreeRatePct: Double = DEFAULT_RISK_FREE_RATE_PCT
    ): PortfolioAnalyticsSnapshot {
        val positive = holdings.filter { it.currentValue.isFinite() && it.currentValue > 0.0 }
        if (positive.isEmpty()) {
            return PortfolioAnalyticsSnapshot(
                selectedBenchmark = selectedBenchmark,
                benchmarkDisplayName = selectedBenchmark.label,
                totalHoldings = 0,
                computedAtMillis = nowMillis
            )
        }

        val totalValue = positive.sumOf { it.currentValue }
        if (!totalValue.isFinite() || totalValue <= 0.0) {
            return PortfolioAnalyticsSnapshot(
                selectedBenchmark = selectedBenchmark,
                benchmarkDisplayName = selectedBenchmark.label,
                totalHoldings = positive.size,
                computedAtMillis = nowMillis
            )
        }

        // 1. Precompute sector median P/E & industry median 1D–1Y returns from local Room universe (0 API calls)
        val peBySector = HashMap<String, MutableList<Double>>()
        val ret1DBySector = HashMap<String, MutableList<Double>>()
        val ret1WBySector = HashMap<String, MutableList<Double>>()
        val ret1MBySector = HashMap<String, MutableList<Double>>()
        val ret3MBySector = HashMap<String, MutableList<Double>>()
        val ret6MBySector = HashMap<String, MutableList<Double>>()
        val ret1YBySector = HashMap<String, MutableList<Double>>()
        for (st in universeStocks) {
            val secKey = normalizeSectorKey(st.metadata.sector)
            if (secKey.isEmpty()) continue
            val pe = st.metadata.fundamentals.peRatio.takeIf { it.isFinite() && it > 0.0 && it < 500.0 }
            if (pe != null) {
                peBySector.getOrPut(secKey) { ArrayList() }.add(pe)
            }
            val rs = st.returnSummary
            val r1d = (rs.return1D ?: st.changePercent.takeIf { st.previousClose > 0.0 })
                ?.takeIf { it.isFinite() && abs(it) < 100.0 }
            if (r1d != null) ret1DBySector.getOrPut(secKey) { ArrayList() }.add(r1d)
            rs.return1W?.takeIf { it.isFinite() && abs(it) < 300.0 }?.let {
                ret1WBySector.getOrPut(secKey) { ArrayList() }.add(it)
            }
            rs.return1M?.takeIf { it.isFinite() && abs(it) < 500.0 }?.let {
                ret1MBySector.getOrPut(secKey) { ArrayList() }.add(it)
            }
            rs.return3M?.takeIf { it.isFinite() && abs(it) < 1000.0 }?.let {
                ret3MBySector.getOrPut(secKey) { ArrayList() }.add(it)
            }
            rs.return6M?.takeIf { it.isFinite() && abs(it) < 1500.0 }?.let {
                ret6MBySector.getOrPut(secKey) { ArrayList() }.add(it)
            }
            rs.return1Y?.takeIf { it.isFinite() && abs(it) < 2000.0 }?.let {
                ret1YBySector.getOrPut(secKey) { ArrayList() }.add(it)
            }
        }
        val medianPeBySector = peBySector.mapValues { medianOrNull(it.value) }
        val medianRet1DBySector = ret1DBySector.mapValues { medianOrNull(it.value) }
        val medianRet1WBySector = ret1WBySector.mapValues { medianOrNull(it.value) }
        val medianRet1MBySector = ret1MBySector.mapValues { medianOrNull(it.value) }
        val medianRet3MBySector = ret3MBySector.mapValues { medianOrNull(it.value) }
        val medianRet6MBySector = ret6MBySector.mapValues { medianOrNull(it.value) }
        val medianRet1YBySector = ret1YBySector.mapValues { medianOrNull(it.value) }

        // 2. Normalized alias benchmark lookup + daily return maps for Nifty 50 (Beta & vs Nifty) and Sensex
        val normalizedBenchMap = buildNormalizedBenchmarkMap(benchmarkCandlesBySymbol)
        val niftyCandles = lookupIndexCandles(normalizedBenchMap, NIFTY_50_ALIASES, minSize = 2)
        val sensexCandles = lookupIndexCandles(normalizedBenchMap, SENSEX_ALIASES, minSize = 2)
        val niftyDailyReturns = computeDailyReturnMap(niftyCandles)
        val nifty1D = computeCandle1DReturnPct(niftyCandles)
        val nifty1W = computeCandlePeriodReturnPct(niftyCandles, 7L, 3L, nowMillis)
        val nifty1M = computeCandlePeriodReturnPct(niftyCandles, 30L, 7L, nowMillis)
        val nifty3M = computeCandlePeriodReturnPct(niftyCandles, 90L, 18L, nowMillis)
        val nifty6M = computeCandlePeriodReturnPct(niftyCandles, 180L, 30L, nowMillis)
        val nifty1Y = computeCandlePeriodReturnPct(niftyCandles, 365L, 45L, nowMillis)

        // Publish cached benchmark returns into UnifiedScoreEngine for benchmark-aware RS (0 extra network calls)
        if (nifty1M != null || nifty3M != null || nifty6M != null || nifty1Y != null) {
            UnifiedScoreEngine.publishBenchmarkReturns(
                "NIFTY 50",
                UnifiedScoreEngine.BenchmarkReturns(nifty1M, nifty3M, nifty6M, nifty1Y)
            )
        }
        val nifty500Candles = lookupIndexCandles(normalizedBenchMap, NIFTY_500_ALIASES, minSize = 2)
        if (nifty500Candles.isNotEmpty()) {
            val n5001M = computeCandlePeriodReturnPct(nifty500Candles, 30L, 7L, nowMillis)
            val n5003M = computeCandlePeriodReturnPct(nifty500Candles, 90L, 18L, nowMillis)
            val n5006M = computeCandlePeriodReturnPct(nifty500Candles, 180L, 30L, nowMillis)
            val n5001Y = computeCandlePeriodReturnPct(nifty500Candles, 365L, 45L, nowMillis)
            if (n5001M != null || n5003M != null || n5006M != null || n5001Y != null) {
                UnifiedScoreEngine.publishBenchmarkReturns(
                    "NIFTY 500",
                    UnifiedScoreEngine.BenchmarkReturns(n5001M, n5003M, n5006M, n5001Y)
                )
            }
        }
        val allSectorKeys = HashSet<String>().apply {
            addAll(medianRet1MBySector.keys)
            addAll(medianRet3MBySector.keys)
            addAll(medianRet6MBySector.keys)
            addAll(medianRet1YBySector.keys)
        }
        for (secKey in allSectorKeys) {
            val m1 = medianRet1MBySector[secKey]
            val m3 = medianRet3MBySector[secKey]
            val m6 = medianRet6MBySector[secKey]
            val y1 = medianRet1YBySector[secKey]
            if (m1 != null || m3 != null || m6 != null || y1 != null) {
                UnifiedScoreEngine.publishBenchmarkReturns(
                    secKey,
                    UnifiedScoreEngine.BenchmarkReturns(m1, m3, m6, y1)
                )
            }
        }

        // 3. Per-holding valuation, Beta, divergence status & deterministic SWOT
        var betaWeightedSum = 0.0
        var betaValueSum = 0.0
        var betaCount = 0
        var ddWeightedSum = 0.0
        var ddValueSum = 0.0

        var peWeightSum = 0.0
        var peValSum = 0.0
        var indPeWeightSum = 0.0
        var indPeValSum = 0.0
        var pegWeightSum = 0.0
        var pegValSum = 0.0
        var roceWeightSum = 0.0
        var roceValSum = 0.0

        val bucketWeights = HashMap<String, Double>()
        val unifiedScoresSnapshot = UnifiedScoreEngine.scores.value
        val rows = ArrayList<StockValuationRow>(positive.size)
        val relRows = ArrayList<RelativePerformanceRow>(positive.size)
        val rowsBySymbol = LinkedHashMap<String, StockValuationRow>(positive.size * 2)

        for (item in positive) {
            val stock = item.stock
            val sym = item.holding.symbol.uppercase(Locale.US)
            val altSym = stock?.metadata?.symbol?.uppercase(Locale.US) ?: sym
            val ticker = stock?.metadata?.ticker?.takeIf { it.isNotBlank() }
                ?: item.holding.symbol.substringBefore('.')
            val sectorRaw = stock?.metadata?.sector?.trim().orEmpty()
                .ifBlank { "Other" }
            val secKey = normalizeSectorKey(sectorRaw)
            val mapping = mapSectorToBucketAndIndex(sectorRaw)
            val weightPct = (item.currentValue / totalValue) * 100.0
            bucketWeights[mapping.bucketKey] = (bucketWeights[mapping.bucketKey] ?: 0.0) + weightPct

            val stockCandles = candlesBySymbol[sym]
                ?: candlesBySymbol[altSym]
                ?: stock?.candles.orEmpty()
            val deep = deepDataBySymbol[sym] ?: deepDataBySymbol[altSym]

            // Beta strictly computed locally from daily candles vs Nifty 50; fallback only to real cached beta
            val computedBeta = computeBetaFromReturns(
                stockReturns = computeDailyReturnMap(stockCandles),
                benchmarkReturns = niftyDailyReturns
            )
            val stockBeta = computedBeta
                ?: deep?.metrics?.beta?.takeIf { it.isFinite() && it > 0.0 }
                ?: stock?.technicals?.beta?.takeIf { it.isFinite() && it > 0.0 }
            if (stockBeta != null) {
                betaWeightedSum += stockBeta * item.currentValue
                betaValueSum += item.currentValue
                betaCount++
            }

            if (stock != null && stock.week52High > 0.0 && stock.downFrom52WHighPercent.isFinite()) {
                ddWeightedSum += stock.downFrom52WHighPercent.coerceAtLeast(0.0) * item.currentValue
                ddValueSum += item.currentValue
            }

            val unified = stock?.let { UnifiedScoreEngine.resolveOrCompute(it) }
            val fs = unified?.fsScore ?: stock?.fundamentalSummary?.fundamentalScore ?: 0
            val ts = unified?.tsScore ?: stock?.technicals?.technicalScore ?: 0
            val ms = unified?.msScore
            val rs = unified?.rsScore
            val ss = unified?.ssScore

            val fm = stock?.fundamentalSummary?.metrics
            val pe = deep?.metrics?.peRatio?.takeIf { it.isFinite() && it > 0.0 && it < 500.0 }
                ?: fm?.peRatio?.takeIf { it.isFinite() && it > 0.0 && it < 500.0 }
            val indPe = medianPeBySector[secKey]?.takeIf { it.isFinite() && it > 0.0 }
            val peGapPct = if (pe != null && indPe != null && indPe > 0.0) {
                ((pe - indPe) / indPe) * 100.0
            } else null

            val peg = fm?.pegRatio?.takeIf { it.isFinite() && it > 0.0 && it < 20.0 }
                ?: run {
                    val growth = (fm?.epsTtmGrowthPct ?: fm?.profitTtmGrowthPct ?: fm?.yoyGrowthPct)
                        ?.takeIf { it.isFinite() && it > 1.0 }
                    if (pe != null && growth != null) (pe / growth).takeIf { it.isFinite() && it in 0.05..20.0 } else null
                }

            val roce = deep?.metrics?.rocePct?.takeIf { it.isFinite() && abs(it) < 250.0 }
                ?: fm?.roicPct?.takeIf { it.isFinite() && abs(it) < 250.0 }

            val qoq = fm?.qoqGrowthPct?.takeIf { it.isFinite() && abs(it) < 1000.0 }
            val yoy = fm?.yoyGrowthPct?.takeIf { it.isFinite() && abs(it) < 1000.0 }

            val ret1D = stock?.returnSummary?.return1D?.takeIf { it.isFinite() && abs(it) < 100.0 }
                ?: stock?.changePercent?.takeIf { stock.previousClose > 0.0 && it.isFinite() && abs(it) < 100.0 }
                ?: computeCandle1DReturnPct(stockCandles)
            val ret1W = stock?.returnSummary?.return1W?.takeIf { it.isFinite() }
                ?: computeCandlePeriodReturnPct(stockCandles, 7L, 3L, nowMillis)
            val ret1M = stock?.returnSummary?.return1M?.takeIf { it.isFinite() }
                ?: computeCandlePeriodReturnPct(stockCandles, 30L, 7L, nowMillis)
            val ret3M = stock?.returnSummary?.return3M?.takeIf { it.isFinite() }
                ?: computeCandlePeriodReturnPct(stockCandles, 90L, 18L, nowMillis)
            val ret6M = stock?.returnSummary?.return6M?.takeIf { it.isFinite() }
                ?: computeCandlePeriodReturnPct(stockCandles, 180L, 30L, nowMillis)
            val ret1Y = stock?.returnSummary?.return1Y?.takeIf { it.isFinite() }
                ?: computeCandlePeriodReturnPct(stockCandles, 365L, 45L, nowMillis)

            val (resolvedSecLabel, sectorIndexCandles) = resolveSectorBenchmarkWithFallback(mapping, normalizedBenchMap)
            val secIdx1D = computeCandle1DReturnPct(sectorIndexCandles)
            val secIdx1W = computeCandlePeriodReturnPct(sectorIndexCandles, 7L, 3L, nowMillis)
            val secIdx1M = computeCandlePeriodReturnPct(sectorIndexCandles, 30L, 7L, nowMillis)
            val secIdx3M = computeCandlePeriodReturnPct(sectorIndexCandles, 90L, 18L, nowMillis)
            val secIdx6M = computeCandlePeriodReturnPct(sectorIndexCandles, 180L, 30L, nowMillis)
            val secIdx1Y = computeCandlePeriodReturnPct(sectorIndexCandles, 365L, 45L, nowMillis)

            if (secKey.isNotEmpty() && resolvedSecLabel != "Nifty 50" && resolvedSecLabel != "Nifty 500" &&
                (secIdx1M != null || secIdx3M != null || secIdx6M != null || secIdx1Y != null)
            ) {
                UnifiedScoreEngine.publishBenchmarkReturns(
                    secKey,
                    UnifiedScoreEngine.BenchmarkReturns(secIdx1M, secIdx3M, secIdx6M, secIdx1Y)
                )
            }

            val indRet1D = medianRet1DBySector[secKey]
            val indRet1W = medianRet1WBySector[secKey]
            val indRet1M = medianRet1MBySector[secKey]
            val indRet3M = medianRet3MBySector[secKey]
            val indRet6M = medianRet6MBySector[secKey]
            val indRet1Y = medianRet1YBySector[secKey]

            val vsSectorPct: Double? = when {
                ret1Y != null && secIdx1Y != null -> ret1Y - secIdx1Y
                ret1Y != null && indRet1Y != null -> ret1Y - indRet1Y
                ret3M != null && secIdx3M != null -> ret3M - secIdx3M
                ret3M != null && indRet3M != null -> ret3M - indRet3M
                else -> null
            }

            val vsNiftyPct: Double? = when {
                ret1Y != null && nifty1Y != null -> ret1Y - nifty1Y
                ret3M != null && nifty3M != null -> ret3M - nifty3M
                ret1M != null && nifty1M != null -> ret1M - nifty1M
                else -> null
            }

            val status = evaluateDivergenceStatus(
                fs = fs,
                ts = ts,
                ms = ms,
                peGapPct = peGapPct,
                peg = peg,
                vsSectorPct = vsSectorPct
            )

            relRows.add(
                RelativePerformanceRow(
                    symbol = item.holding.symbol,
                    ticker = ticker,
                    sector = sectorRaw,
                    weightPct = weightPct,
                    mappedSectorIndexName = mapping.indexName,
                    sectorBenchmarkLabel = resolvedSecLabel,
                    verdictStatus = status,
                    vsNifty = RelativePeriodReturns(
                        d1 = excessOrNull(ret1D, nifty1D),
                        w1 = excessOrNull(ret1W, nifty1W),
                        m1 = excessOrNull(ret1M, nifty1M),
                        m3 = excessOrNull(ret3M, nifty3M),
                        m6 = excessOrNull(ret6M, nifty6M),
                        y1 = excessOrNull(ret1Y, nifty1Y)
                    ),
                    // Resolved sector index with documented fallback (Nifty Bank for financials, Nifty 500 -> Nifty 50 otherwise)
                    vsSector = RelativePeriodReturns(
                        d1 = excessOrNull(ret1D, secIdx1D),
                        w1 = excessOrNull(ret1W, secIdx1W),
                        m1 = excessOrNull(ret1M, secIdx1M),
                        m3 = excessOrNull(ret3M, secIdx3M),
                        m6 = excessOrNull(ret6M, secIdx6M),
                        y1 = excessOrNull(ret1Y, secIdx1Y)
                    ),
                    // Local universe peer median (>= 2 peers) — NEVER substitute Nifty 50!
                    vsIndustry = RelativePeriodReturns(
                        d1 = excessOrNull(ret1D, indRet1D),
                        w1 = excessOrNull(ret1W, indRet1W),
                        m1 = excessOrNull(ret1M, indRet1M),
                        m3 = excessOrNull(ret3M, indRet3M),
                        m6 = excessOrNull(ret6M, indRet6M),
                        y1 = excessOrNull(ret1Y, indRet1Y)
                    ),
                    stockD1 = ret1D,
                    benchNiftyD1 = nifty1D,
                    benchSectorD1 = secIdx1D,
                    benchIndustryD1 = indRet1D
                )
            )

            if (pe != null) {
                peWeightSum += pe * item.currentValue
                peValSum += item.currentValue
            }
            if (indPe != null) {
                indPeWeightSum += indPe * item.currentValue
                indPeValSum += item.currentValue
            }
            if (peg != null) {
                pegWeightSum += peg * item.currentValue
                pegValSum += item.currentValue
            }
            if (roce != null) {
                roceWeightSum += roce * item.currentValue
                roceValSum += item.currentValue
            }

            val stockRisk = PortfolioRiskAndValuationMath.computeStockRiskMetrics(
                stockCandles = stockCandles,
                benchmarkReturns = niftyDailyReturns,
                fallbackBeta = stockBeta,
                riskFreeRatePct = riskFreeRatePct,
                nowMillis = nowMillis
            )
            val valuationIntel = PortfolioRiskAndValuationMath.buildValuationIntelligence(
                peRatio = pe,
                industryPe = indPe,
                peGapPct = peGapPct,
                peg = peg,
                stock = stock,
                deep = deep
            )
            val sectorIntel = PortfolioRiskAndValuationMath.buildSectorIntelligence(
                broadBucket = mapping.bucketKey.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) },
                exactIndustry = sectorRaw,
                mappedIndexName = mapping.indexName,
                resolvedBenchmarkLabel = resolvedSecLabel,
                secIdx3MPct = secIdx3M,
                nifty3MPct = nifty3M,
                stockTsScore = ts
            )
            val peerIntel = stock?.let {
                PortfolioRiskAndValuationMath.buildPeerIntelligence(
                    targetStock = it,
                    universeStocks = universeStocks,
                    unifiedScores = unifiedScoresSnapshot,
                    deepDataBySymbol = deepDataBySymbol
                )
            }

            val row = StockValuationRow(
                symbol = item.holding.symbol,
                ticker = ticker,
                companyName = stock?.metadata?.companyName ?: ticker,
                sector = sectorRaw,
                mappedSectorIndexName = mapping.indexName,
                mappedSectorIndexSymbol = mapping.yahooSymbol,
                currentValue = item.currentValue,
                weightPct = weightPct,
                peRatio = pe,
                industryPe = indPe,
                peGapPct = peGapPct,
                peg = peg,
                rocePct = roce,
                qoqGrowthPct = qoq,
                yoyGrowthPct = yoy,
                vsSectorPct = vsSectorPct,
                vsNiftyPct = vsNiftyPct,
                fsScore = fs,
                tsScore = ts,
                msScore = ms,
                rsScore = rs,
                ssScore = ss,
                stockBeta = stockRisk.beta ?: stockBeta,
                return1MPct = ret1M,
                return3MPct = ret3M,
                return1YPct = ret1Y,
                status = status,
                localSwot = buildLocalSwotBullets(
                    ticker = ticker,
                    sector = sectorRaw,
                    fs = fs,
                    ts = ts,
                    ms = ms,
                    rs = rs,
                    ss = ss,
                    pe = pe,
                    indPe = indPe,
                    peGapPct = peGapPct,
                    peg = peg,
                    roce = roce,
                    qoq = qoq,
                    yoy = yoy,
                    vsSectorPct = vsSectorPct,
                    vsNiftyPct = vsNiftyPct,
                    status = status
                ),
                masScore = unified?.masScore,
                totalScore = unified?.totalScore,
                valuationIntelligence = valuationIntel,
                sectorIntelligence = sectorIntel,
                stockRiskMetrics = stockRisk,
                peerIntelligence = peerIntel
            )
            rows.add(row)
            rowsBySymbol[sym] = row
            rowsBySymbol[altSym] = row
        }

        rows.sortByDescending { it.weightPct }
        relRows.sortByDescending { it.weightPct }

        val relativeSummary = if (relRows.isNotEmpty()) {
            RelativePortfolioSummary(
                vsNifty = weightedPeriodReturns(relRows) { it.vsNifty },
                vsSector = weightedPeriodReturns(relRows) { it.vsSector },
                vsIndustry = weightedPeriodReturns(relRows) { it.vsIndustry },
                benchNiftyD1 = weightedNullable(relRows) { it.benchNiftyD1 },
                benchSectorD1 = weightedNullable(relRows) { it.benchSectorD1 },
                benchIndustryD1 = weightedNullable(relRows) { it.benchIndustryD1 }
            )
        } else null

        val weightedBeta = if (betaValueSum > 0.0) betaWeightedSum / betaValueSum else null
        val weightedDrawdown = if (ddValueSum > 0.0) ddWeightedSum / ddValueSum else null
        val weightedPe = if (peValSum > 0.0) peWeightSum / peValSum else null
        val weightedIndPe = if (indPeValSum > 0.0) indPeWeightSum / indPeValSum else null
        val weightedPeg = if (pegValSum > 0.0) pegWeightSum / pegValSum else null
        val weightedRoce = if (roceValSum > 0.0) roceWeightSum / roceValSum else null

        val (riskLevel, riskReason) = computeRiskLevel(weightedBeta, weightedDrawdown)

        // 4. Sector rebalancing drift (> 5% deviation from Nifty benchmark weights)
        val driftItems = bucketWeights.map { (bucket, w) ->
            val benchW = NIFTY_BENCHMARK_WEIGHTS[bucket] ?: 0.0
            SectorDriftItem(
                sector = bucket.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) },
                portfolioWeightPct = w,
                benchmarkWeightPct = benchW,
                driftPct = w - benchW
            )
        }.sortedByDescending { abs(it.driftPct) }
        val primaryDriftAlert = driftItems.firstOrNull { it.isAlert }

        // 5. Portfolio return vs selected benchmark (1M / 3M / 1Y)
        val port1M = computePortfolioWindowReturnPct(positive, candlesBySymbol, 30L, 7L, nowMillis)
        val port3M = computePortfolioWindowReturnPct(positive, candlesBySymbol, 90L, 18L, nowMillis)
        val port1Y = computePortfolioWindowReturnPct(positive, candlesBySymbol, 365L, 45L, nowMillis)

        val (benchLabel, bench1M, bench3M, bench1Y) = when (selectedBenchmark) {
            PortfolioBenchmarkOption.NIFTY_50 -> {
                BenchReturnTuple("Nifty 50", nifty1M, nifty3M, nifty1Y)
            }
            PortfolioBenchmarkOption.SENSEX -> {
                BenchReturnTuple(
                    "Sensex",
                    computeCandlePeriodReturnPct(sensexCandles, 30L, 7L, nowMillis),
                    computeCandlePeriodReturnPct(sensexCandles, 90L, 18L, nowMillis),
                    computeCandlePeriodReturnPct(sensexCandles, 365L, 45L, nowMillis)
                )
            }
            PortfolioBenchmarkOption.SECTOR_INDEX -> {
                // Use the top-weighted holding's NSE sectoral index ONLY if genuinely mapped & cached.
                // NEVER silently substitute Nifty 50 when missing!
                val topRow = rows.firstOrNull()
                val secIdxSym = topRow?.mappedSectorIndexSymbol
                val secIdxName = topRow?.mappedSectorIndexName ?: "Sector Index"
                val secCandles = secIdxSym?.let { benchmarkCandlesBySymbol[it] }.orEmpty()
                if (secIdxSym == null || secCandles.size < 10) {
                    BenchReturnTuple(secIdxName, null, null, null)
                } else {
                    BenchReturnTuple(
                        secIdxName,
                        computeCandlePeriodReturnPct(secCandles, 30L, 7L, nowMillis),
                        computeCandlePeriodReturnPct(secCandles, 90L, 18L, nowMillis),
                        computeCandlePeriodReturnPct(secCandles, 365L, 45L, nowMillis)
                    )
                }
            }
        }

        val benchmarkAvailable = bench1M != null || bench3M != null || bench1Y != null
        val periodBars = listOf(
            BenchmarkPeriodBar(
                key = "1m",
                label = "1M",
                portfolioReturnPct = port1M,
                benchmarkReturnPct = bench1M,
                excessReturnPct = if (port1M != null && bench1M != null) port1M - bench1M else null,
                benchmarkLabel = benchLabel
            ),
            BenchmarkPeriodBar(
                key = "3m",
                label = "3M",
                portfolioReturnPct = port3M,
                benchmarkReturnPct = bench3M,
                excessReturnPct = if (port3M != null && bench3M != null) port3M - bench3M else null,
                benchmarkLabel = benchLabel
            ),
            BenchmarkPeriodBar(
                key = "1y",
                label = "1Y",
                portfolioReturnPct = port1Y,
                benchmarkReturnPct = bench1Y,
                excessReturnPct = if (port1Y != null && bench1Y != null) port1Y - bench1Y else null,
                benchmarkLabel = benchLabel
            )
        )

        // 6. Crisp 2-line local rule-based summary (0 API calls)
        val pePart = if (weightedPe != null) {
            val indPart = weightedIndPe?.let { String.format(Locale.US, " vs Ind %.1fx", it) }.orEmpty()
            String.format(Locale.US, "Wtd P/E %.1fx%s", weightedPe, indPart)
        } else {
            "Wtd P/E N/A"
        }
        val betaPart = weightedBeta?.let { String.format(Locale.US, "β %.2f", it) } ?: "β N/A"
        val line1 = "$pePart • $betaPart (${riskLevel.label} Risk)" +
            (weightedRoce?.let { String.format(Locale.US, " • ROCE %.1f%%", it) }.orEmpty())

        val driftPart = primaryDriftAlert?.let {
            String.format(Locale.US, "%s %+.1f%% drift", it.sector, it.driftPct)
        } ?: "Balanced vs Nifty"
        val leaderCount = rows.count { it.status == ValuationDivergenceStatus.LEADER }
        val fundWeakCount = rows.count { it.status == ValuationDivergenceStatus.FUND_STRONG_TREND_WEAK }
        val stretchedOrTrap = rows.count {
            it.status == ValuationDivergenceStatus.STRETCHED || it.status == ValuationDivergenceStatus.TRAP
        }
        val flagParts = buildList {
            if (leaderCount > 0) add("$leaderCount Leader")
            if (fundWeakCount > 0) add("$fundWeakCount Fund↑/Tech↓")
            if (stretchedOrTrap > 0) add("$stretchedOrTrap Stretched/Trap")
        }
        val line2 = if (flagParts.isNotEmpty()) {
            "$driftPart • ${flagParts.joinToString(", ")}"
        } else {
            "$driftPart • No divergence flags"
        }

        val advancedRisk = PortfolioRiskAndValuationMath.computePortfolioAdvancedRisk(
            holdings = positive,
            totalValue = totalValue,
            candlesBySymbol = candlesBySymbol,
            niftyDailyReturns = niftyDailyReturns,
            weightedBeta = weightedBeta,
            riskFreeRatePct = riskFreeRatePct,
            nowMillis = nowMillis
        )

        return PortfolioAnalyticsSnapshot(
            selectedBenchmark = selectedBenchmark,
            benchmarkDisplayName = benchLabel,
            benchmarkAvailable = benchmarkAvailable,
            totalValue = totalValue,
            weightedBeta = weightedBeta,
            betaCoverageCount = betaCount,
            totalHoldings = positive.size,
            weightedDrawdown52WPct = weightedDrawdown,
            weightedPe = weightedPe,
            weightedIndustryPe = weightedIndPe,
            weightedPeg = weightedPeg,
            weightedRocePct = weightedRoce,
            riskLevel = riskLevel,
            riskReason = riskReason,
            driftItems = driftItems,
            primaryDriftAlert = primaryDriftAlert,
            periodBars = periodBars,
            valuationRows = rows,
            relativePerformanceRows = relRows,
            relativePortfolioSummary = relativeSummary,
            rowsBySymbol = rowsBySymbol,
            localSummaryLine1 = line1,
            localSummaryLine2 = line2,
            computedAtMillis = nowMillis,
            advancedRisk = advancedRisk,
            riskFreeRatePct = riskFreeRatePct
        )
    }

    private fun weightedNullable(
        rows: List<RelativePerformanceRow>,
        selector: (RelativePerformanceRow) -> Double?
    ): Double? {
        var num = 0.0
        var den = 0.0
        for (r in rows) {
            val v = selector(r) ?: continue
            if (!v.isFinite() || r.weightPct <= 0.0) continue
            num += v * r.weightPct
            den += r.weightPct
        }
        return if (den > 0.0) num / den else null
    }

    private fun weightedPeriodReturns(
        rows: List<RelativePerformanceRow>,
        selector: (RelativePerformanceRow) -> RelativePeriodReturns
    ): RelativePeriodReturns = RelativePeriodReturns(
        d1 = weightedNullable(rows) { selector(it).d1 },
        w1 = weightedNullable(rows) { selector(it).w1 },
        m1 = weightedNullable(rows) { selector(it).m1 },
        m3 = weightedNullable(rows) { selector(it).m3 },
        m6 = weightedNullable(rows) { selector(it).m6 },
        y1 = weightedNullable(rows) { selector(it).y1 }
    )

    private data class BenchReturnTuple(
        val label: String,
        val r1M: Double?,
        val r3M: Double?,
        val r1Y: Double?
    )

    private fun evaluateDivergenceStatus(
        fs: Int,
        ts: Int,
        ms: Int?,
        peGapPct: Double?,
        peg: Double?,
        vsSectorPct: Double?
    ): ValuationDivergenceStatus {
        if (fs >= 70 && ts <= 35) return ValuationDivergenceStatus.FUND_STRONG_TREND_WEAK
        if (fs >= 70 && (ms != null && ms >= 65) && (vsSectorPct != null && vsSectorPct > 0.0)) {
            return ValuationDivergenceStatus.LEADER
        }
        if (peGapPct != null && peGapPct > 30.0 && peg != null && peg > 2.0) {
            return ValuationDivergenceStatus.STRETCHED
        }
        if (peGapPct != null && peGapPct < -15.0 && (fs < 50 || (vsSectorPct != null && vsSectorPct < -10.0))) {
            return ValuationDivergenceStatus.TRAP
        }
        if (fs == 0 && ts == 0 && peGapPct == null) return ValuationDivergenceStatus.UNAVAILABLE
        return ValuationDivergenceStatus.BALANCED
    }

    private fun computeRiskLevel(
        weightedBeta: Double?,
        weightedDrawdown52WPct: Double?
    ): Pair<PortfolioRiskLevel, String> {
        var score = 0
        if (weightedBeta != null) {
            score += when {
                weightedBeta > 1.25 -> 2
                weightedBeta >= 0.85 -> 1
                else -> 0
            }
        } else {
            score += 1
        }
        if (weightedDrawdown52WPct != null) {
            score += when {
                weightedDrawdown52WPct >= 22.0 -> 2
                weightedDrawdown52WPct >= 10.0 -> 1
                else -> 0
            }
        }
        return when {
            score >= 3 -> PortfolioRiskLevel.HIGH to "High β or deep 52W drawdown"
            score >= 1 -> PortfolioRiskLevel.MED to "Moderate volatility & drawdown"
            else -> PortfolioRiskLevel.LOW to "Defensive β & low drawdown"
        }
    }

    private fun buildLocalSwotBullets(
        ticker: String,
        sector: String,
        fs: Int,
        ts: Int,
        ms: Int?,
        rs: Int?,
        ss: Int?,
        pe: Double?,
        indPe: Double?,
        peGapPct: Double?,
        peg: Double?,
        roce: Double?,
        qoq: Double?,
        yoy: Double?,
        vsSectorPct: Double?,
        vsNiftyPct: Double?,
        status: ValuationDivergenceStatus
    ): StockLocalSwotBullets {
        val strengths = ArrayList<String>(3)
        val weaknesses = ArrayList<String>(3)
        val opportunities = ArrayList<String>(3)
        val threats = ArrayList<String>(3)

        if (fs >= 70) strengths.add("Strong fundamentals (FS $fs/100).")
        else if (fs in 1..49) weaknesses.add("Subdued fundamental score (FS $fs/100).")

        if (ts >= 65) strengths.add("Bullish technical momentum (TS $ts/100).")
        else if (ts in 1..35) weaknesses.add("Weak technical trend (TS $ts/100).")

        if (roce != null) {
            if (roce >= 18.0) strengths.add(String.format(Locale.US, "Healthy capital efficiency (ROCE %.1f%%).", roce))
            else if (roce < 10.0) weaknesses.add(String.format(Locale.US, "Low return on capital (ROCE %.1f%%).", roce))
        }
        if (ms != null && ms >= 65) strengths.add("Resilient margin profile (MS $ms/100).")
        if (ss != null && ss >= 65) strengths.add("Supportive institutional/promoter holding (SS $ss/100).")
        else if (ss != null && ss < 40) threats.add("Shareholding trend shows distribution (SS $ss/100).")

        if (pe != null && indPe != null && peGapPct != null) {
            if (peGapPct <= -10.0 && fs >= 55) {
                opportunities.add(String.format(Locale.US, "Trades %.0f%% below %s median P/E (%.1fx vs %.1fx).", abs(peGapPct), sector, pe, indPe))
            } else if (peGapPct > 30.0) {
                threats.add(String.format(Locale.US, "Valuation premium (+%.0f%% vs Ind P/E %.1fx).", peGapPct, indPe))
            }
        }
        if (peg != null && peg > 2.0) threats.add(String.format(Locale.US, "Elevated PEG ratio (%.2f) leaves limited margin of safety.", peg))
        else if (peg != null && peg in 0.1..1.2) opportunities.add(String.format(Locale.US, "Growth-adjusted valuation attractive (PEG %.2f).", peg))

        if (status == ValuationDivergenceStatus.FUND_STRONG_TREND_WEAK) {
            opportunities.add("Fundamental-technical divergence (FS≥70, TS≤35): watch for reversal confirmation.")
        }
        if (vsSectorPct != null) {
            if (vsSectorPct > 5.0) strengths.add(String.format(Locale.US, "Outperforming %s by %+.1f%%.", sector, vsSectorPct))
            else if (vsSectorPct < -10.0) weaknesses.add(String.format(Locale.US, "Lagging %s by %.1f%%.", sector, vsSectorPct))
        }
        if (vsNiftyPct != null && vsNiftyPct < -12.0) {
            threats.add(String.format(Locale.US, "Trailing Nifty 50 by %.1f%%.", vsNiftyPct))
        }
        if (qoq != null && qoq > 10.0) opportunities.add(String.format(Locale.US, "Positive quarterly growth momentum (%+.1f%% QoQ).", qoq))
        if (yoy != null && yoy < -5.0) threats.add(String.format(Locale.US, "YoY earnings/sales contraction (%.1f%%).", yoy))
        if (rs != null && rs >= 70) strengths.add("Strong multi-period return score (RS $rs/100).")

        if (strengths.isEmpty()) strengths.add("$ticker lacks enough standout strength metrics in cached data.")
        if (weaknesses.isEmpty()) weaknesses.add("No major local weakness flag triggered.")
        if (opportunities.isEmpty()) opportunities.add("Monitor next quarterly results & sector breakout.")
        if (threats.isEmpty()) threats.add("Watch broader market volatility and valuation compression.")

        return StockLocalSwotBullets(
            strengths = strengths.take(3),
            weaknesses = weaknesses.take(3),
            opportunities = opportunities.take(3),
            threats = threats.take(3)
        )
    }

    private fun computeDailyReturnMap(candles: List<OhlcCandle>): Map<Long, Double> {
        if (candles.size < 22) return emptyMap()
        val byDay = sortedMapOf<Long, Double>()
        for (c in candles) {
            if (c.timestampSec <= 0L || !c.close.isFinite() || c.close <= 0.0) continue
            val dayKey = istEpochDayFromSec(c.timestampSec)
            byDay[dayKey] = c.close
        }
        if (byDay.size < 22) return emptyMap()
        val entries = byDay.entries.toList()
        val returns = HashMap<Long, Double>(entries.size)
        for (i in 1 until entries.size) {
            val prev = entries[i - 1].value
            val curr = entries[i].value
            if (prev > 0.0) {
                val r = (curr - prev) / prev
                if (r.isFinite() && abs(r) < 0.35) {
                    returns[entries[i].key] = r
                }
            }
        }
        return returns
    }

    private fun computeBetaFromReturns(
        stockReturns: Map<Long, Double>,
        benchmarkReturns: Map<Long, Double>
    ): Double? {
        if (stockReturns.size < 20 || benchmarkReturns.size < 20) return null
        val pairs = ArrayList<Pair<Double, Double>>(minOf(stockReturns.size, benchmarkReturns.size))
        for ((day, sr) in stockReturns) {
            val br = benchmarkReturns[day] ?: continue
            pairs.add(sr to br)
        }
        if (pairs.size < 20) return null
        val meanS = pairs.sumOf { it.first } / pairs.size
        val meanB = pairs.sumOf { it.second } / pairs.size
        var cov = 0.0
        var varB = 0.0
        for ((sr, br) in pairs) {
            val ds = sr - meanS
            val db = br - meanB
            cov += ds * db
            varB += db * db
        }
        if (varB <= 1e-8) return null
        val beta = cov / varB
        return beta.takeIf { it.isFinite() && it in 0.1..4.0 }
    }

    private fun computeCandlePeriodReturnPct(
        candles: List<OhlcCandle>,
        daysBack: Long,
        graceDays: Long,
        nowMillis: Long
    ): Double? {
        if (candles.size < 5) return null
        val latest = candles.lastOrNull { it.timestampSec > 0L && it.close.isFinite() && it.close > 0.0 }
            ?: return null
        val cutoffSec = (nowMillis - daysBack * 86_400_000L) / 1000L
        val maxAnchorSec = (nowMillis - (daysBack - graceDays).coerceAtLeast(1L) * 86_400_000L) / 1000L

        var bestBeforeTs = Long.MIN_VALUE
        var bestBeforeClose: Double? = null
        var earliestTs = Long.MAX_VALUE
        var earliestClose: Double? = null

        for (c in candles) {
            if (c.timestampSec <= 0L || !c.close.isFinite() || c.close <= 0.0) continue
            if (c.timestampSec <= cutoffSec && c.timestampSec > bestBeforeTs) {
                bestBeforeTs = c.timestampSec
                bestBeforeClose = c.close
            }
            if (c.timestampSec <= maxAnchorSec && c.timestampSec < earliestTs) {
                earliestTs = c.timestampSec
                earliestClose = c.close
            }
        }
        val anchor = bestBeforeClose ?: earliestClose ?: return null
        if (anchor <= 0.0) return null
        return ((latest.close - anchor) / anchor) * 100.0
    }

    private fun computeCandle1DReturnPct(candles: List<OhlcCandle>): Double? {
        if (candles.size < 2) return null
        val byDay = sortedMapOf<Long, Double>()
        for (c in candles) {
            if (c.timestampSec <= 0L || !c.close.isFinite() || c.close <= 0.0) continue
            byDay[istEpochDayFromSec(c.timestampSec)] = c.close
        }
        if (byDay.size < 2) return null
        val values = byDay.values.toList()
        val prev = values[values.size - 2]
        val curr = values[values.size - 1]
        if (prev <= 0.0) return null
        val pct = ((curr - prev) / prev) * 100.0
        return pct.takeIf { it.isFinite() && abs(it) < 50.0 }
    }

    private fun excessOrNull(stockReturnPct: Double?, benchmarkReturnPct: Double?): Double? {
        if (stockReturnPct == null || benchmarkReturnPct == null) return null
        val diff = stockReturnPct - benchmarkReturnPct
        return diff.takeIf { it.isFinite() }
    }

    private fun computePortfolioWindowReturnPct(
        holdings: List<PortfolioHoldingUi>,
        candlesBySymbol: Map<String, List<OhlcCandle>>,
        daysBack: Long,
        graceDays: Long,
        nowMillis: Long
    ): Double? {
        val cutoffSec = (nowMillis - daysBack * 86_400_000L) / 1000L
        val maxAnchorSec = (nowMillis - (daysBack - graceDays).coerceAtLeast(1L) * 86_400_000L) / 1000L
        var currSum = 0.0
        var baseSum = 0.0
        var count = 0
        for (item in holdings) {
            val qty = item.holding.quantity
            if (!qty.isFinite() || qty <= 0.0) continue
            val price = item.stock?.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: item.holding.avgBuyPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: continue
            val sym = item.holding.symbol.uppercase(Locale.US)
            val altSym = item.stock?.metadata?.symbol?.uppercase(Locale.US) ?: sym
            val candles = candlesBySymbol[sym] ?: candlesBySymbol[altSym] ?: continue
            var bestBeforeTs = Long.MIN_VALUE
            var bestBeforeClose: Double? = null
            var earliestTs = Long.MAX_VALUE
            var earliestClose: Double? = null
            for (c in candles) {
                if (c.timestampSec <= 0L || !c.close.isFinite() || c.close <= 0.0) continue
                if (c.timestampSec <= cutoffSec && c.timestampSec > bestBeforeTs) {
                    bestBeforeTs = c.timestampSec
                    bestBeforeClose = c.close
                }
                if (c.timestampSec <= maxAnchorSec && c.timestampSec < earliestTs) {
                    earliestTs = c.timestampSec
                    earliestClose = c.close
                }
            }
            val anchor = bestBeforeClose ?: earliestClose ?: continue
            if (anchor > 0.0) {
                currSum += price * qty
                baseSum += anchor * qty
                count++
            }
        }
        if (count == 0 || baseSum <= 0.0) return null
        return ((currSum - baseSum) / baseSum) * 100.0
    }

    private fun normalizeSectorKey(raw: String?): String =
        raw?.trim()?.uppercase(Locale.US).orEmpty().takeIf { it != "UNKNOWN" }.orEmpty()

    private fun medianOrNull(values: List<Double>): Double? {
        if (values.size < 2) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid]
        }
    }

    private fun istEpochDayFromSec(timestampSec: Long): Long {
        val sec = if (timestampSec > 10_000_000_000L) timestampSec / 1000L else timestampSec
        return (sec + 19_800L) / 86_400L
    }
}
