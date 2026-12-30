package com.example.data.remote

import android.util.Log
import com.example.domain.model.AiFundamentalAnalysis
import com.example.domain.model.AiPortfolioReview
import com.example.domain.model.AiStockAnalysis
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CorporateAnnouncement
import com.example.domain.model.IntradayStock
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.QuickAiTake
import com.example.domain.model.StockActionVerdict
import com.example.domain.model.StockDeepFinancialData
import com.example.domain.model.StockSwotAnalysis
import com.example.domain.model.SwotFinding
import com.example.domain.model.normalizeStockActionVerdict
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.example.data.local.AiStockCacheStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale

interface PortfolioAiService {
    suspend fun analyzeStock(stock: IntradayStock, holding: PortfolioHolding?): Result<AiStockAnalysis>
    suspend fun analyzeStockWithContext(
        stock: IntradayStock,
        holding: PortfolioHolding?,
        deepData: StockDeepFinancialData? = null,
        newsSummary: NewsSentimentSummary? = null,
        announcements: List<CorporateAnnouncement> = emptyList()
    ): Result<AiStockAnalysis> = analyzeStock(stock, holding)
    suspend fun reviewPortfolio(items: List<Pair<IntradayStock, PortfolioHolding>>): Result<AiPortfolioReview>
    suspend fun quickAnalyzeStock(
        symbol: String,
        ticker: String,
        summaryJson: String
    ): Result<QuickAiTake> = Result.failure(UnsupportedOperationException("Quick AI not supported"))
}

interface StockFundamentalAiService {
    suspend fun analyzeStockFundamentals(
        stock: IntradayStock,
        deepData: StockDeepFinancialData?,
        newsSummary: NewsSentimentSummary?
    ): Result<AiFundamentalAnalysis>
}

interface StockSwotAiService {
    suspend fun analyzeStockSwot(
        stock: IntradayStock,
        deepData: StockDeepFinancialData?,
        newsSummary: NewsSentimentSummary?,
        announcements: List<CorporateAnnouncement>,
        sourceReferences: List<String>,
        dataFingerprint: String,
        canonicalKey: String
    ): Result<StockSwotAnalysis>
}

internal fun interface GeminiJsonCaller {
    suspend fun generateJson(
        modelName: String,
        systemPrompt: String,
        userPrompt: String,
        schema: Schema
    ): String
}

class PortfolioAiRepository internal constructor(
    private val jsonCaller: GeminiJsonCaller,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val retryDelayMillis: suspend (Long) -> Unit = { ms -> delay(ms) }
) : PortfolioAiService, StockFundamentalAiService, StockSwotAiService {

    constructor() : this(
        jsonCaller = FirebaseGeminiJsonCaller()
    )

    private val stockAnalysisSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "action" to Schema.enumeration(
                    values = listOf("Strong Buy", "Buy", "Hold", "Sell", "Strong Sell"),
                    description = "Unified actionable verdict grounded in FS, TS, RS, SS, and SWOT balance. Never return Neutral."
                ),
                "confidence" to Schema.enumeration(
                    values = listOf("High", "Medium", "Low"),
                    description = "Confidence level based on signal alignment and data completeness"
                ),
                "reason" to Schema.string(description = "Concise one-line rationale referencing FS, TS, RS, SS, and SWOT balance"),
                "risk" to Schema.string(description = "Concise one-line primary risk or invalidation trigger"),
                "swotCounts" to Schema.obj(
                    properties = mapOf(
                        "s" to Schema.integer(description = "Estimated count of verified strengths"),
                        "w" to Schema.integer(description = "Estimated count of verified weaknesses"),
                        "o" to Schema.integer(description = "Estimated count of verified opportunities"),
                        "t" to Schema.integer(description = "Estimated count of verified threats")
                    )
                ),
                "stance" to Schema.enumeration(
                    values = listOf("Strong Bullish", "Bullish", "Neutral / Hold", "Caution / Weak", "Bearish"),
                    description = "Overall AI investment and momentum stance aligned with action"
                ),
                "headline" to Schema.string(description = "Concise one-line verdict referencing TS and FS alignment"),
                "technicalSummary" to Schema.string(description = "Multi-timeframe Technical Score analysis across intraday (1m, 5m, 15m, 30m, 1H) and positional (Daily, Weekly) plus RSI, MACD, VWAP"),
                "timeframeHighlights" to Schema.array(
                    items = Schema.string(),
                    description = "Short bullet insights for key timeframes like Intraday (1m-15m), Hourly (30m-1H), and Swing (Daily-Weekly)"
                ),
                "fundamentalSummary" to Schema.string(description = "Fundamental Score analysis covering Sales, Profit, EPS, and EBITDA growth across QoQ, Q(YoY), TTM, and Y(YoY) plus ROE, ROIC, margins, D/E, and P/E"),
                "growthDrivers" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 3 key bullish technical or fundamental strengths"
                ),
                "keyRisks" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 3 key risks, valuation concerns, or conflicting timeframe signals"
                ),
                "actionPlan" to Schema.string(description = "Concise key levels (VWAP, Pivots, 52W High/Low) and monitoring plan for the holding")
            ),
            optionalProperties = listOf("stance", "confidence", "reason", "risk", "swotCounts")
        )
    }

    private val portfolioReviewSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "overallHealth" to Schema.enumeration(
                    values = listOf("Strong", "Balanced", "Selective Caution", "High Risk"),
                    description = "Overall portfolio health rating"
                ),
                "headline" to Schema.string(description = "Concise summary of portfolio TS momentum and FS quality"),
                "sectorAndDiversification" to Schema.string(description = "Assessment of sector concentration and market-cap mix"),
                "multiTimeframeMomentum" to Schema.string(description = "How portfolio holdings align across intraday and Daily/Weekly TS plus RSI, MACD, and VWAP positioning"),
                "fundamentalQualitySummary" to Schema.string(description = "Aggregate Sales/Profit/EPS/EBITDA growth, ROE/ROIC, D/E, and P/E valuation assessment"),
                "topStrengths" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 3 strongest holdings or portfolio tailwinds"
                ),
                "watchouts" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 3 holdings or risk factors to watch closely"
                )
            )
        )
    }

    private val quickTakeSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "verdict" to Schema.enumeration(
                    values = listOf("Strong Buy", "Buy", "Hold", "Sell", "Strong Sell"),
                    description = "Crisp actionable verdict strictly matching the supplied JSON metrics."
                ),
                "bullets" to Schema.array(
                    items = Schema.string(),
                    description = "4 to 5 concise, factual bullets summarizing scores, valuation gap, sector relativity, and key risk."
                )
            )
        )
    }

    private val fundamentalAnalysisSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "overallVerdict" to Schema.enumeration(
                    values = listOf(
                        "Strong Fundamentals",
                        "Solid / Compounder",
                        "Balanced / Fair",
                        "Moderate Weakness",
                        "High Fundamental Risk"
                    ),
                    description = "Overall fundamental quality verdict"
                ),
                "overallAssessment" to Schema.string(
                    description = "Concise 2-3 sentence fundamental assessment referencing FS, P&L growth, margins, return ratios, leverage, and valuation"
                ),
                "fundamentalDrivers" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 4 concrete fundamental strengths backed by the provided financial figures"
                ),
                "weaknesses" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 3 fundamental weaknesses or decelerating metrics from the provided figures"
                ),
                "financialRisks" to Schema.array(
                    items = Schema.string(),
                    description = "2 to 3 financial, leverage, valuation, shareholding, or news-flow risks"
                )
            )
        )
    }

    private val swotAnalysisSchema by lazy {
        val findingSchema = Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Short 3-7 word stock-specific headline"),
                "detail" to Schema.string(description = "Concise 1-2 sentence explanation backed strictly by provided financial, shareholding, announcement, or news data"),
                "metricTag" to Schema.string(
                    description = "Optional short quantitative figure from provided data such as 'ROE 22.4%' or 'Rev +18% YoY'",
                    nullable = true
                )
            ),
            optionalProperties = listOf("metricTag")
        )
        Schema.obj(
            properties = mapOf(
                "overallStance" to Schema.enumeration(
                    values = listOf("Favorable", "Balanced", "Cautious", "High Risk"),
                    description = "Overall SWOT balance based strictly on provided verified data"
                ),
                "executiveSummary" to Schema.string(
                    description = "Concise 1-2 sentence synthesis of the company's SWOT profile"
                ),
                "strengths" to Schema.array(
                    items = findingSchema,
                    description = "2 to 4 stock-specific Strengths covering positive business fundamentals, margins, growth, balance sheet, or competitive positioning backed by provided data"
                ),
                "weaknesses" to Schema.array(
                    items = findingSchema,
                    description = "2 to 4 stock-specific Weaknesses covering financial weaknesses, decelerating metrics, valuation stretch, leverage, or shareholding declines backed by provided data"
                ),
                "opportunities" to Schema.array(
                    items = findingSchema,
                    description = "2 to 4 stock-specific Opportunities covering growth momentum, sector tailwinds, expansion signals, or positive corporate developments grounded in provided data"
                ),
                "threats" to Schema.array(
                    items = findingSchema,
                    description = "2 to 4 stock-specific Threats covering competitive pressure, regulatory/macro risks, margin compression risks, or negative corporate/news factors grounded in provided data"
                ),
                "dataLimitationsNote" to Schema.string(
                    description = "Clear concise note if any financial statement, shareholding, or corporate announcement fields were N/A or unavailable; omit or empty if full data was present",
                    nullable = true
                )
            ),
            optionalProperties = listOf("dataLimitationsNote")
        )
    }

    @Volatile
    private var primaryCooldownUntilMillis: Long = 0L

    override suspend fun analyzeStock(
        stock: IntradayStock,
        holding: PortfolioHolding?
    ): Result<AiStockAnalysis> = analyzeStockWithContext(
        stock = stock,
        holding = holding,
        deepData = null,
        newsSummary = null,
        announcements = emptyList()
    )

    override suspend fun analyzeStockWithContext(
        stock: IntradayStock,
        holding: PortfolioHolding?,
        deepData: StockDeepFinancialData?,
        newsSummary: NewsSentimentSummary?,
        announcements: List<CorporateAnnouncement>
    ): Result<AiStockAnalysis> {
        return try {
            val cacheStore = AiStockCacheStore.getSharedOrNull()
            val cached = cacheStore?.getFreshStockAnalysis(stock.metadata.symbol, clockMillis())
            if (cached != null) {
                return Result.success(cached.copy(symbol = stock.metadata.symbol))
            }

            val prompt = buildStockPrompt(
                stock = stock,
                holding = holding,
                deepData = deepData,
                newsSummary = newsSummary,
                announcements = announcements
            )
            val json = generateJsonWithFallback(
                systemPrompt = STOCK_SYSTEM_INSTRUCTION,
                userPrompt = prompt,
                schema = stockAnalysisSchema,
                contextLabel = "Stock AI analysis (${stock.metadata.symbol})"
            )
            val analysis = withContext(Dispatchers.Default) {
                val rawAction = json.optString("action", "").trim()
                val rawStance = json.optString("stance", "").trim()
                val verdict = normalizeStockActionVerdict(rawAction)
                    ?: normalizeStockActionVerdict(rawStance)
                    ?: StockActionVerdict.HOLD
                AiStockAnalysis(
                    symbol = stock.metadata.symbol,
                    stance = rawStance.ifBlank { verdict.label },
                    headline = json.optString("headline", "").trim(),
                    technicalSummary = json.optString("technicalSummary", "").trim(),
                    timeframeHighlights = json.optStringList("timeframeHighlights"),
                    fundamentalSummary = json.optString("fundamentalSummary", "").trim(),
                    growthDrivers = json.optStringList("growthDrivers"),
                    keyRisks = json.optStringList("keyRisks"),
                    actionPlan = json.optString("actionPlan", "").trim(),
                    generatedAtMillis = clockMillis(),
                    action = verdict.label,
                    confidence = json.optString("confidence", "").trim(),
                    reason = json.optString("reason", "").trim(),
                    risk = json.optString("risk", "").trim(),
                    analysisMode = "Swing"
                )
            }
            if (analysis.headline.isBlank() &&
                analysis.technicalSummary.isBlank() &&
                analysis.fundamentalSummary.isBlank()
            ) {
                throw IllegalStateException("Gemini returned an incomplete stock analysis. Please retry.")
            }
            cacheStore?.putStockAnalysis(analysis)
            Result.success(analysis)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Stock AI analysis failed for ${stock.metadata.symbol}: ${e.message}")
            Result.failure(IllegalStateException(formatUserFacingError(e)))
        }
    }

    suspend fun analyzeChartinkStock(stock: com.example.data.model.Stock): Result<AiStockAnalysis> {
        return try {
            val cacheStore = AiStockCacheStore.getSharedOrNull()
            val cached = cacheStore?.getFreshStockAnalysis(stock.symbol, clockMillis())
            if (cached != null) {
                return Result.success(cached.copy(symbol = stock.symbol))
            }

            val fund = stock.fundamentals
            val fundSummary = if (fund != null) {
                buildString {
                    appendLine("Fundamental Score (FS): ${fund.overallScore?.toString() ?: "N/A"} (${fund.growthClassification})")
                    appendLine("P/E: ${fund.peRatio ?: "N/A"}, P/B: ${fund.pbRatio ?: "N/A"}, ROE: ${fund.roe?.let { "$it%" } ?: "N/A"}, ROCE: ${fund.roce?.let { "$it%" } ?: "N/A"}, D/E: ${fund.debtToEquity ?: "N/A"}")
                    appendLine("Operating Margin: ${fund.operatingMargin?.let { "$it%" } ?: "N/A"}, Piotroski F-Score: ${fund.piotroskiFScore ?: "N/A"}")
                    appendLine("Revenue Growth YoY: ${fund.revenueGrowthYoY}, Net Profit Growth YoY: ${fund.netProfitGrowthYoY}, 3Y Profit CAGR: ${fund.threeYearProfitCagr}")
                    appendLine("Shareholding: Promoter=${fund.promoterHolding ?: "N/A"}%, FII=${fund.fiiHolding ?: "N/A"}%, DII=${fund.diiHolding ?: "N/A"}%")
                    appendLine("Growth Verdict: ${fund.growthVerdict}")
                }
            } else {
                "Fundamental metrics unavailable for this symbol."
            }
            val userPrompt = """
                Analyze Indian stock ${stock.symbol} (${stock.name}, ${stock.exchange}, Sector: ${stock.sector}, Cap: ${stock.marketCapCategory}).
                Live Price: ₹${String.format(Locale.US, "%.2f", stock.price)} (${String.format(Locale.US, "%+.2f%%", stock.changePercent)})
                Open: ₹${String.format(Locale.US, "%.2f", stock.open)} | Day High/Low: ₹${String.format(Locale.US, "%.2f", stock.dayHigh)} / ₹${String.format(Locale.US, "%.2f", stock.dayLow)}
                52W High/Low: ₹${String.format(Locale.US, "%.2f", stock.high52W)} / ₹${String.format(Locale.US, "%.2f", stock.low52W)}
                Volume: ${stock.volume} (Avg: ${stock.avgVolume}, RVOL: ${String.format(Locale.US, "%.2fx", stock.rVol)})
                Technical Indicators: Rating=${stock.technicalRating}, RSI(14)=${String.format(Locale.US, "%.1f", stock.rsi)}, MACD=${stock.macdSignal}, Supertrend=${stock.supertrendSignal}
                Moving Averages & VWAP: EMA20=₹${String.format(Locale.US, "%.2f", stock.ema20)}, EMA50=₹${String.format(Locale.US, "%.2f", stock.ema50)}, EMA200=₹${String.format(Locale.US, "%.2f", stock.ema200)}, VWAP=₹${String.format(Locale.US, "%.2f", stock.vwap)}
                Triggered Scanner Condition: ${stock.triggeredCondition.ifBlank { "Atlas Live Screener" }}
                $fundSummary
            """.trimIndent()

            val json = generateJsonWithFallback(
                systemPrompt = STOCK_SYSTEM_INSTRUCTION,
                userPrompt = userPrompt,
                schema = stockAnalysisSchema,
                contextLabel = "Chartink Stock AI analysis (${stock.symbol})"
            )
            val analysis = withContext(Dispatchers.Default) {
                val rawAction = json.optString("action", "").trim()
                val rawStance = json.optString("stance", "").trim()
                val verdict = normalizeStockActionVerdict(rawAction)
                    ?: normalizeStockActionVerdict(rawStance)
                    ?: StockActionVerdict.HOLD
                AiStockAnalysis(
                    symbol = stock.symbol,
                    stance = rawStance.ifBlank { verdict.label },
                    headline = json.optString("headline", "").trim(),
                    technicalSummary = json.optString("technicalSummary", "").trim(),
                    timeframeHighlights = json.optStringList("timeframeHighlights"),
                    fundamentalSummary = json.optString("fundamentalSummary", "").trim(),
                    growthDrivers = json.optStringList("growthDrivers"),
                    keyRisks = json.optStringList("keyRisks"),
                    actionPlan = json.optString("actionPlan", "").trim(),
                    generatedAtMillis = clockMillis(),
                    action = verdict.label,
                    confidence = json.optString("confidence", "").trim(),
                    reason = json.optString("reason", "").trim(),
                    risk = json.optString("risk", "").trim(),
                    analysisMode = "Swing"
                )
            }
            if (analysis.headline.isBlank() &&
                analysis.technicalSummary.isBlank() &&
                analysis.fundamentalSummary.isBlank()
            ) {
                throw IllegalStateException("Gemini returned an incomplete stock analysis. Please retry.")
            }
            cacheStore?.putStockAnalysis(analysis)
            Result.success(analysis)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Chartink stock AI analysis failed for ${stock.symbol}: ${e.message}")
            Result.failure(IllegalStateException(formatUserFacingError(e)))
        }
    }

    override suspend fun reviewPortfolio(
        items: List<Pair<IntradayStock, PortfolioHolding>>
    ): Result<AiPortfolioReview> {
        if (items.isEmpty()) {
            return Result.failure(IllegalArgumentException("Add stocks to your portfolio before requesting an AI review."))
        }
        return try {
            val prompt = buildPortfolioPrompt(items)
            val json = generateJsonWithFallback(
                systemPrompt = PORTFOLIO_SYSTEM_INSTRUCTION,
                userPrompt = prompt,
                schema = portfolioReviewSchema,
                contextLabel = "Portfolio AI review"
            )
            val review = AiPortfolioReview(
                overallHealth = json.optString("overallHealth", "Balanced").ifBlank { "Balanced" },
                headline = json.optString("headline", "").trim(),
                sectorAndDiversification = json.optString("sectorAndDiversification", "").trim(),
                multiTimeframeMomentum = json.optString("multiTimeframeMomentum", "").trim(),
                fundamentalQualitySummary = json.optString("fundamentalQualitySummary", "").trim(),
                topStrengths = json.optStringList("topStrengths"),
                watchouts = json.optStringList("watchouts"),
                generatedAtMillis = clockMillis()
            )
            if (review.headline.isBlank() &&
                review.fundamentalQualitySummary.isBlank() &&
                review.multiTimeframeMomentum.isBlank()
            ) {
                throw IllegalStateException("Gemini returned an incomplete portfolio review. Please retry.")
            }
            Result.success(review)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Portfolio AI review failed: ${e.message}")
            Result.failure(IllegalStateException(formatUserFacingError(e)))
        }
    }

    override suspend fun quickAnalyzeStock(
        symbol: String,
        ticker: String,
        summaryJson: String
    ): Result<QuickAiTake> {
        return try {
            val prompt = """
                Analyze $ticker strictly from this compact JSON summary and return a crisp verdict plus 4 to 5 concise bullets (max 18 words each). Never fabricate missing fields.
                JSON: $summaryJson
            """.trimIndent()
            val json = generateJsonWithFallback(
                systemPrompt = QUICK_STOCK_SYSTEM_INSTRUCTION,
                userPrompt = prompt,
                schema = quickTakeSchema,
                contextLabel = "Quick AI ($ticker)"
            )
            val verdict = normalizeStockActionVerdict(json.optString("verdict", "Hold"))?.label ?: "Hold"
            val bullets = json.optStringList("bullets").take(5)
            if (bullets.isEmpty()) {
                throw IllegalStateException("Gemini returned an empty Quick AI summary.")
            }
            val take = QuickAiTake(
                symbol = symbol,
                verdict = verdict,
                bullets = bullets,
                generatedAtMillis = clockMillis()
            )
            AiStockCacheStore.getSharedOrNull()?.putQuickTake(take)
            Result.success(take)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Quick AI failed for $ticker: ${e.message}")
            Result.failure(IllegalStateException(formatUserFacingError(e)))
        }
    }

    override suspend fun analyzeStockFundamentals(
        stock: IntradayStock,
        deepData: StockDeepFinancialData?,
        newsSummary: NewsSentimentSummary?
    ): Result<AiFundamentalAnalysis> {
        return try {
            val cacheStore = AiStockCacheStore.getSharedOrNull()
            val cached = cacheStore?.getFreshFundamentalAnalysis(stock.metadata.symbol, clockMillis())
            if (cached != null) {
                return Result.success(cached.copy(symbol = stock.metadata.symbol))
            }

            val prompt = buildFundamentalPrompt(stock, deepData, newsSummary)
            val json = generateJsonWithFallback(
                systemPrompt = FUNDAMENTAL_SYSTEM_INSTRUCTION,
                userPrompt = prompt,
                schema = fundamentalAnalysisSchema,
                contextLabel = "Fundamental AI analysis (${stock.metadata.symbol})"
            )
            val analysis = withContext(Dispatchers.Default) {
                AiFundamentalAnalysis(
                    symbol = stock.metadata.symbol,
                    overallVerdict = json.optString("overallVerdict", "Balanced / Fair").ifBlank { "Balanced / Fair" },
                    overallAssessment = json.optString("overallAssessment", "").trim(),
                    fundamentalDrivers = json.optStringList("fundamentalDrivers"),
                    weaknesses = json.optStringList("weaknesses"),
                    financialRisks = json.optStringList("financialRisks"),
                    generatedAtMillis = clockMillis()
                )
            }
            if (analysis.overallAssessment.isBlank() &&
                analysis.fundamentalDrivers.isEmpty() &&
                analysis.financialRisks.isEmpty()
            ) {
                throw IllegalStateException("Gemini returned an incomplete fundamental analysis. Please retry.")
            }
            cacheStore?.putFundamentalAnalysis(analysis)
            Result.success(analysis)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Fundamental AI analysis failed for ${stock.metadata.symbol}: ${e.message}")
            Result.failure(IllegalStateException(formatUserFacingError(e)))
        }
    }

    override suspend fun analyzeStockSwot(
        stock: IntradayStock,
        deepData: StockDeepFinancialData?,
        newsSummary: NewsSentimentSummary?,
        announcements: List<CorporateAnnouncement>,
        sourceReferences: List<String>,
        dataFingerprint: String,
        canonicalKey: String
    ): Result<StockSwotAnalysis> {
        return try {
            val prompt = buildSwotPrompt(stock, deepData, newsSummary, announcements)
            val json = generateJsonWithFallback(
                systemPrompt = SWOT_SYSTEM_INSTRUCTION,
                userPrompt = prompt,
                schema = swotAnalysisSchema,
                contextLabel = "SWOT AI analysis (${stock.metadata.symbol})"
            )
            val strengths = json.optSwotFindingList("strengths")
            val weaknesses = json.optSwotFindingList("weaknesses")
            val opportunities = json.optSwotFindingList("opportunities")
            val threats = json.optSwotFindingList("threats")
            if (strengths.isEmpty() && weaknesses.isEmpty() && opportunities.isEmpty() && threats.isEmpty()) {
                throw IllegalStateException("Gemini returned an incomplete SWOT analysis. Please retry.")
            }
            val limitationsRaw = if (json.isNull("dataLimitationsNote")) "" else json.optString("dataLimitationsNote", "").trim()
            val analysis = StockSwotAnalysis(
                canonicalKey = canonicalKey,
                symbol = stock.metadata.symbol,
                ticker = stock.metadata.ticker,
                companyName = stock.metadata.companyName,
                exchange = stock.metadata.exchange,
                overallStance = json.optString("overallStance", "Balanced").ifBlank { "Balanced" },
                executiveSummary = json.optString("executiveSummary", "").trim(),
                strengths = strengths,
                weaknesses = weaknesses,
                opportunities = opportunities,
                threats = threats,
                sourceReferences = sourceReferences,
                dataLimitationsNote = limitationsRaw.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) },
                dataFingerprint = dataFingerprint,
                analyzedAtMillis = clockMillis()
            )
            Result.success(analysis)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "SWOT AI analysis failed for ${stock.metadata.symbol}: ${e.message}")
            Result.failure(IllegalStateException(formatUserFacingError(e)))
        }
    }

    private suspend fun generateJsonWithFallback(
        systemPrompt: String,
        userPrompt: String,
        schema: Schema,
        contextLabel: String
    ): JSONObject {
        val now = clockMillis()
        val remainingQuotaCooldownMs = remainingQuotaCooldownMillis(now)
        if (remainingQuotaCooldownMs > 0L) {
            val mins = ((remainingQuotaCooldownMs + 59_999L) / 60_000L).coerceAtLeast(1L)
            throw QuotaCircuitOpenException(
                "Gemini daily quota cooldown active (~$mins min remaining). Cached analyses remain available."
            )
        }

        val candidateOrder = if (now < primaryCooldownUntilMillis) {
            listOf(FALLBACK_FREE_MODEL, PRIMARY_FREE_MODEL)
        } else {
            listOf(PRIMARY_FREE_MODEL, FALLBACK_FREE_MODEL)
        }

        var lastError: Throwable? = null

        for ((index, modelName) in candidateOrder.withIndex()) {
            val maxAttemptsForModel = 1
            for (attempt in 1..maxAttemptsForModel) {
                try {
                    val rawJson = withTimeout(AI_TIMEOUT_MS) {
                        jsonCaller.generateJson(
                            modelName = modelName,
                            systemPrompt = systemPrompt,
                            userPrompt = userPrompt,
                            schema = schema
                        )
                    }.trim()
                    if (rawJson.isBlank()) {
                        throw IllegalStateException("Gemini model returned an empty response.")
                    }
                    if (modelName == PRIMARY_FREE_MODEL) {
                        primaryCooldownUntilMillis = 0L
                    }
                    resetQuotaCircuit()
                    return withContext(Dispatchers.Default) { JSONObject(rawJson) }
                } catch (e: CancellationException) {
                    if (e is TimeoutCancellationException) {
                        lastError = e
                        Log.w(TAG, "$contextLabel timed out after ${AI_TIMEOUT_MS / 1000}s on $modelName")
                        if (modelName == PRIMARY_FREE_MODEL) {
                            primaryCooldownUntilMillis = clockMillis() + PRIMARY_COOLDOWN_MS
                        }
                        if (index < candidateOrder.lastIndex) {
                            break
                        }
                    } else {
                        throw e
                    }
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "$contextLabel failed on $modelName (attempt $attempt): ${e.message}")

                    // Circuit-break immediately on HTTP 429 / QuotaExceededException to prevent retry loops
                    if (isQuotaExhaustedError(e)) {
                        recordQuotaExhausted(clockMillis())
                        throw e
                    }

                    // Do not waste fallback/retries on hard network offline or auth failures
                    if (isNetworkOfflineError(e) || isAuthOrAppCheckError(e)) {
                        throw e
                    }

                    if (modelName == PRIMARY_FREE_MODEL && isHighDemandOrTransientError(e)) {
                        primaryCooldownUntilMillis = clockMillis() + PRIMARY_COOLDOWN_MS
                    }

                    if (index < candidateOrder.lastIndex && isFallbackEligibleError(e)) {
                        break
                    }
                    throw e
                }
            }
        }

        throw (lastError ?: IllegalStateException("AI analysis failed."))
    }

    private fun buildStockPrompt(
        stock: IntradayStock,
        holding: PortfolioHolding?,
        deepData: StockDeepFinancialData? = null,
        newsSummary: NewsSentimentSummary? = null,
        announcements: List<CorporateAnnouncement> = emptyList()
    ): String {
        val m = stock.metadata
        val ts = stock.technicals
        val fs = stock.fundamentalSummary
        val fm = fs.metrics
        val tsByTf = ChartTimeframe.entries.joinToString(", ") { tf ->
            val summary = stock.technicalsByTimeframe[tf] ?: ts
            "${tf.label}: ${summary.technicalScore}/100 (${summary.technicalRating.label})"
        }
        fun fmtOpt(v: Double?): String = v?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/A"
        val positionLine = if (holding != null && holding.quantity > 0.0) {
            val buy = if (holding.avgBuyPrice > 0.0) holding.avgBuyPrice else stock.lastPrice
            val pnlPct = if (buy > 0.0) ((stock.lastPrice - buy) / buy) * 100.0 else 0.0
            "Holding: ${String.format(Locale.US, "%.2f", holding.quantity)} shares @ Avg ₹${String.format(Locale.US, "%.2f", buy)} (Unrealized ${String.format(Locale.US, "%+.2f", pnlPct)}%)"
        } else {
            "Holding: Tracked in portfolio"
        }

        val deepMetricsBlock = deepData?.let { dd ->
            val dm = dd.metrics
            val shRows = dd.shareholding?.rows.orEmpty()
                .mapNotNull { row -> row.latestPct?.let { "${row.holderGroup}=${String.format(Locale.US, "%.1f%%", it)}" } }
                .joinToString(", ")
            buildString {
                appendLine("Verified Deep Fundamentals (${dd.sourceNote ?: "Exchange/Filings"}):")
                if (dm != null) {
                    appendLine("- Ratios: P/E=${dm.peRatio?.let { String.format(Locale.US, "%.1fx", it) } ?: "N/A"}, P/B=${dm.pbRatio?.let { String.format(Locale.US, "%.1fx", it) } ?: "N/A"}, ROE=${fmtOpt(dm.roePct)}, ROCE=${fmtOpt(dm.rocePct)}, OPM=${fmtOpt(dm.opmPct)}, NPM=${fmtOpt(dm.npmPct)}, D/E=${dm.debtToEquity?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"}")
                }
                if (shRows.isNotEmpty()) {
                    appendLine("- Shareholding: $shRows")
                }
            }.trimEnd()
        }.orEmpty()

        val announcementsBlock = if (announcements.isNotEmpty()) {
            "Latest Corporate Actions / Exchange Announcements:\n" +
                announcements.take(5).joinToString("\n") { ann ->
                    val prefix = listOfNotNull(
                        ann.dateText.takeIf { it.isNotBlank() },
                        ann.category.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                    if (prefix.isNotEmpty()) "- [$prefix] ${ann.title}" else "- ${ann.title}"
                }
        } else {
            "Latest Corporate Actions / Exchange Announcements:\n- No recent exchange corporate filings returned."
        }

        val newsBlock = if (newsSummary != null && newsSummary.articles.isNotEmpty()) {
            "Latest Relevant News (Overall ${newsSummary.overallSentiment.label}, ${newsSummary.articles.size} headlines):\n" +
                newsSummary.articles.take(5).joinToString("\n") { art ->
                    "- [${art.sentiment.label}] ${art.title}" +
                        if (art.publisher.isNotBlank()) " (${art.publisher})" else ""
                }
        } else {
            "Latest Relevant News:\n- No recent verified company headlines returned."
        }

        val unified = com.example.domain.indicator.UnifiedScoreEngine.resolveOrCompute(stock)
        val rs = unified.rsSummary
        val rsLine = if (rs.hasAnyMultiPeriodData) {
            "Return Score (RS): ${rs.returnScore}/100 (${rs.rating.label})"
        } else {
            "Return Score (RS): N/A"
        }
        val ss = unified.ssSummary
        val ssLine = if (ss.hasData) {
            "Shareholding Score (SS): ${ss.score}/100 (${ss.displayTierLabel})"
        } else {
            "Shareholding Score (SS): N/A"
        }
        val msLine = unified.msScore?.let { "Margin Score (MS): $it/100 (${unified.msRating.label})" }
            ?: "Margin Score (MS): N/A"
        val masLine = unified.masScore?.let { "Moving Avg Score (MAS): $it/100 (${unified.masAboveCount}/${unified.masAvailableCount} EMAs)" }
            ?: "Moving Avg Score (MAS): N/A"

        return """
            Analyze this Indian NSE/BSE portfolio stock strictly from the verified quantitative metrics, latest news, and corporate actions below. Cover company fundamentals, technical indicators, latest relevant news, corporate actions, key strengths, risks, and actionable key levels.
            STRICT GROUNDING: Never fabricate financial figures, earnings numbers, news headlines, or corporate actions. If any data block is unavailable, omit unsupported claims.
            ACTION VERDICT RULE: Set "action" to EXACTLY ONE of "Strong Buy", "Buy", "Hold", "Sell", or "Strong Sell" (never "Neutral"), combining FS, TS, RS, SS, MS, MAS, and net SWOT balance ((S + O) - (W + T)): >=75 Strong Buy, 60-74 Buy, 40-59 Hold, 25-39 Sell, <25 Strong Sell. Also return "confidence" ("High"|"Medium"|"Low"), concise 1-line "reason", concise 1-line "risk", and "swotCounts" (s, w, o, t).

            Stock: ${m.ticker} (${m.companyName}) | Exchange: ${m.exchange} | Sector: ${m.sector} | Cap: ${m.marketCapCategory.label} (₹${m.marketCapCr} Cr)
            Price: ₹${String.format(Locale.US, "%.2f", stock.lastPrice)} (${String.format(Locale.US, "%+.2f", stock.changePercent)}%) | PrevClose: ₹${String.format(Locale.US, "%.2f", stock.previousClose)}
            $positionLine
            52W Range: Low ₹${String.format(Locale.US, "%.2f", stock.week52Low)} (+${String.format(Locale.US, "%.1f", stock.upFrom52WLowPercent)}% from low) .. High ₹${String.format(Locale.US, "%.2f", stock.week52High)} (${String.format(Locale.US, "%.1f", stock.downFrom52WHighPercent)}% from high)
            Volume: ${stock.volume} (vs 1D ago: ${stock.oneDayAgoVolume}, vs 1W avg: ${stock.dailyWeekAvgVolume}, vs 15D avg: ${stock.fifteenDayAvgVolume}, vs 1M avg: ${stock.oneMonthAvgVolume})
            Composite Inputs: $rsLine | $ssLine | $msLine | $masLine

            Technical Score (TradingView Consensus):
            - Active Signal: ${ts.primarySignal.label}
            - Timeframe Matrix: $tsByTf
            - Indicators: RSI(14)=${String.format(Locale.US, "%.1f", ts.rsi14)}, MACD=${String.format(Locale.US, "%.2f", ts.macdLine)} vs Signal=${String.format(Locale.US, "%.2f", ts.macdSignal)}, VWAP=₹${String.format(Locale.US, "%.2f", ts.vwap)}
            - Pivots: S2=₹${String.format(Locale.US, "%.1f", ts.pivots.s2)}, S1=₹${String.format(Locale.US, "%.1f", ts.pivots.s1)}, P=₹${String.format(Locale.US, "%.1f", ts.pivots.pivot)}, R1=₹${String.format(Locale.US, "%.1f", ts.pivots.r1)}, R2=₹${String.format(Locale.US, "%.1f", ts.pivots.r2)}

            Fundamental Score (${unified.fsScore}/100 - ${unified.fsTierLabel} • ${unified.fsRating.label}):
            - Composite Growth: QoQ=${String.format(Locale.US, "%.1f", fm.qoqGrowthPct)}%, Q(YoY)=${String.format(Locale.US, "%.1f", fm.qoqYoyGrowthPct)}%, TTM=${String.format(Locale.US, "%.1f", fm.ttmGrowthPct)}%, Y(YoY)=${String.format(Locale.US, "%.1f", fm.yoyGrowthPct)}%
            - Sales Growth: QoQ=${fmtOpt(fm.salesQoqGrowthPct)}, Q(YoY)=${fmtOpt(fm.salesQoqYoyGrowthPct)}, TTM=${fmtOpt(fm.salesTtmGrowthPct)}, Y(YoY)=${fmtOpt(fm.salesYoyGrowthPct)}
            - Profit Growth: QoQ=${fmtOpt(fm.profitQoqGrowthPct)}, Q(YoY)=${fmtOpt(fm.profitQoqYoyGrowthPct)}, TTM=${fmtOpt(fm.profitTtmGrowthPct)}, Y(YoY)=${fmtOpt(fm.profitYoyGrowthPct)}
            - EPS Growth: QoQ=${fmtOpt(fm.epsQoqGrowthPct)}, Q(YoY)=${fmtOpt(fm.epsQoqYoyGrowthPct)}, TTM=${fmtOpt(fm.epsTtmGrowthPct)}, Y(YoY)=${fmtOpt(fm.epsYoyGrowthPct)}
            - EBITDA Growth: QoQ=${fmtOpt(fm.ebitdaQoqGrowthPct)}, Q(YoY)=${fmtOpt(fm.ebitdaQoqYoyGrowthPct)}, TTM=${fmtOpt(fm.ebitdaTtmGrowthPct)}, Y(YoY)=${fmtOpt(fm.ebitdaYoyGrowthPct)}
            - Valuation & Quality: P/E=${String.format(Locale.US, "%.1f", fm.peRatio)}x, ROE=${String.format(Locale.US, "%.1f", fm.roePct)}%, ROIC=${fmtOpt(fm.roicPct)}, OPM=${fmtOpt(fm.operatingMarginPct)}, NPM=${fmtOpt(fm.netMarginPct)}, D/E=${fm.debtToEquity?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"}

            $deepMetricsBlock

            $announcementsBlock

            $newsBlock
        """.trimIndent()
    }

    private fun buildPortfolioPrompt(items: List<Pair<IntradayStock, PortfolioHolding>>): String {
        val totalInvested = items.sumOf { (s, h) ->
            val buy = if (h.avgBuyPrice > 0.0) h.avgBuyPrice else s.lastPrice
            buy * h.quantity
        }
        val totalCurrent = items.sumOf { (s, h) -> s.lastPrice * h.quantity }.coerceAtLeast(0.01)
        val totalPnl = totalCurrent - totalInvested
        val totalPnlPct = if (totalInvested > 0.0) (totalPnl / totalInvested) * 100.0 else 0.0
        val avgFs = items.map { it.first.fundamentalSummary.fundamentalScore }.average().toInt()

        fun fmtOpt(v: Double?): String = v?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "N/A"

        val sortedHoldings = items.sortedByDescending { (s, h) -> s.lastPrice * h.quantity }.take(MAX_PORTFOLIO_ITEMS_IN_PROMPT)
        val rows = sortedHoldings.joinToString("\n") { (s, h) ->
            val value = s.lastPrice * h.quantity
            val weightPct = (value / totalCurrent) * 100.0
            val buy = if (h.avgBuyPrice > 0.0) h.avgBuyPrice else s.lastPrice
            val holdingPnlPct = if (buy > 0.0) ((s.lastPrice - buy) / buy) * 100.0 else 0.0
            val fm = s.fundamentalSummary.metrics
            val m15 = (s.technicalsByTimeframe[ChartTimeframe.M15] ?: s.technicals).technicalScore
            val h1 = (s.technicalsByTimeframe[ChartTimeframe.H1] ?: s.technicals).technicalScore
            val d1 = (s.technicalsByTimeframe[ChartTimeframe.D1] ?: s.technicals).technicalScore
            val w1 = (s.technicalsByTimeframe[ChartTimeframe.W1] ?: s.technicals).technicalScore
            val macdState = if (s.technicals.isMacdBullish) "Bullish" else "Bearish"
            val vwapRelation = if (s.lastPrice >= s.technicals.vwap) "AboveVWAP" else "BelowVWAP"

            "- ${s.metadata.ticker} (${s.metadata.exchange}, ${s.metadata.sector}, ${s.metadata.marketCapCategory.label}, Wt=${String.format(Locale.US, "%.1f", weightPct)}%): " +
                "LTP=₹${String.format(Locale.US, "%.1f", s.lastPrice)} (${String.format(Locale.US, "%+.2f", s.changePercent)}%), " +
                "PosP&L=${String.format(Locale.US, "%+.1f", holdingPnlPct)}%, " +
                "FS=${s.fundamentalSummary.fundamentalScore}/100 (${com.example.domain.indicator.FundamentalScoreEngine.tierLabelForScore(s.fundamentalSummary.fundamentalScore)} • ${s.fundamentalSummary.fundamentalRating.label}), " +
                "TTM[Sales=${fmtOpt(fm.salesTtmGrowthPct)}, Profit=${fmtOpt(fm.profitTtmGrowthPct)}, EPS=${fmtOpt(fm.epsTtmGrowthPct)}, EBITDA=${fmtOpt(fm.ebitdaTtmGrowthPct)}], " +
                "PE=${String.format(Locale.US, "%.1f", fm.peRatio)}x, ROE=${String.format(Locale.US, "%.1f", fm.roePct)}%, ROIC=${fmtOpt(fm.roicPct)}, D/E=${fm.debtToEquity?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"}, " +
                "TS[15m=$m15, 1H=$h1, 1D=$d1, 1W=$w1], RSI=${String.format(Locale.US, "%.1f", s.technicals.rsi14)}, MACD=$macdState, $vwapRelation, 52WHiGap=${String.format(Locale.US, "%.1f", s.downFrom52WHighPercent)}%"
        }
        val truncationNote = if (items.size > MAX_PORTFOLIO_ITEMS_IN_PROMPT) {
            "\n(Showing top $MAX_PORTFOLIO_ITEMS_IN_PROMPT of ${items.size} holdings by value)"
        } else {
            ""
        }

        return """
            Review this Indian NSE/BSE stock portfolio holistically using each holding's fundamentals, financial growth (Sales/Profit/EPS/EBITDA), technical indicators (TS 15m/1H/Daily/Weekly, RSI, MACD, VWAP), strengths, risks, and overall health assessment:

            Portfolio Totals: Holdings=${items.size}, Invested=₹${String.format(Locale.US, "%.0f", totalInvested)}, CurrentValue=₹${String.format(Locale.US, "%.0f", totalCurrent)}, UnrealizedP&L=₹${String.format(Locale.US, "%+.0f", totalPnl)} (${String.format(Locale.US, "%+.2f", totalPnlPct)}%), AvgFS=$avgFs/100$truncationNote

            Holdings Data:
            $rows
        """.trimIndent()
    }

    private fun isHighDemandOrTransientError(e: Throwable): Boolean {
        if (e is TimeoutCancellationException) return true
        val msg = collectErrorChainText(e)
        return msg.contains("503") ||
            msg.contains("high demand") ||
            msg.contains("overloaded") ||
            msg.contains("temporarily unavailable") ||
            msg.contains("unavailable") ||
            msg.contains("try again later") ||
            msg.contains("internal error") ||
            msg.contains("500") ||
            msg.contains("timeout") ||
            msg.contains("timed out")
    }

    private fun isQuotaExhaustedError(e: Throwable): Boolean {
        val msg = collectErrorChainText(e)
        return msg.contains("429") ||
            msg.contains("resource_exhausted") ||
            msg.contains("quota") ||
            msg.contains("rate limit") ||
            msg.contains("too many requests")
    }

    private fun isFallbackEligibleError(e: Throwable): Boolean {
        if (isHighDemandOrTransientError(e) || isQuotaExhaustedError(e)) return true
        val msg = collectErrorChainText(e)
        return msg.contains("not found") ||
            msg.contains("404") ||
            msg.contains("not supported") ||
            msg.contains("empty response") ||
            e is org.json.JSONException
    }

    private fun isAuthOrAppCheckError(e: Throwable): Boolean {
        val msg = collectErrorChainText(e)
        return msg.contains("403") ||
            msg.contains("app check") ||
            msg.contains("appcheck") ||
            msg.contains("attestation") ||
            msg.contains("permission_denied") ||
            msg.contains("permission denied") ||
            msg.contains("unauthorized") ||
            msg.contains("api key")
    }

    private fun isNetworkOfflineError(e: Throwable): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            if (cur is UnknownHostException || cur is ConnectException || cur is SocketTimeoutException) {
                return true
            }
            if (cur is IOException && (cur.message?.lowercase(Locale.US)?.contains("failed to connect") == true ||
                    cur.message?.lowercase(Locale.US)?.contains("unable to resolve host") == true ||
                    cur.message?.lowercase(Locale.US)?.contains("network") == true)
            ) {
                return true
            }
            cur = cur.cause
        }
        val msg = collectErrorChainText(e)
        return msg.contains("unable to resolve host") ||
            msg.contains("failed to connect") ||
            msg.contains("no address associated with hostname")
    }

    private fun formatUserFacingError(e: Throwable): String {
        if (e is QuotaCircuitOpenException) {
            return e.message ?: "Gemini AI quota cooldown active. Please try again later."
        }
        if (e is TimeoutCancellationException) {
            return "Gemini AI request timed out after 15s. Please tap Retry."
        }
        if (isAuthOrAppCheckError(e)) {
            return "Gemini AI authorization failed (Firebase App Check). Ensure Google Play services/network are active and tap Retry."
        }
        if (isNetworkOfflineError(e)) {
            return "Unable to reach Gemini AI. Check your internet connection and tap Retry."
        }
        if (isQuotaExhaustedError(e)) {
            return "Daily Gemini API quota reached. Retries paused automatically to prevent timeouts."
        }
        if (isHighDemandOrTransientError(e)) {
            return "Free Gemini models are temporarily experiencing high demand. Please wait a few seconds and tap Retry."
        }
        val raw = e.localizedMessage?.trim().orEmpty()
        return raw.ifEmpty { "AI analysis failed. Please tap Retry." }
    }

    private fun collectErrorChainText(e: Throwable): String {
        val sb = StringBuilder()
        var cur: Throwable? = e
        var depth = 0
        while (cur != null && depth < 6) {
            sb.append(cur::class.java.simpleName).append(' ')
            cur.message?.let { sb.append(it).append(' ') }
            cur = cur.cause
            depth++
        }
        return sb.toString().lowercase(Locale.US)
    }

    private fun JSONObject.optStringList(key: String): List<String> {
        val arr = optJSONArray(key) ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }

    private fun JSONObject.optSwotFindingList(key: String): List<SwotFinding> {
        val arr = optJSONArray(key) ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title", "").trim()
                val detail = obj.optString("detail", "").trim()
                if (title.isEmpty() && detail.isEmpty()) continue
                val tag = if (obj.isNull("metricTag")) null else obj.optString("metricTag", "").trim()
                    .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                add(
                    SwotFinding(
                        title = title.ifEmpty { detail.take(48) },
                        detail = detail.ifEmpty { title },
                        metricTag = tag
                    )
                )
            }
        }
    }

    private fun buildFundamentalPrompt(
        stock: IntradayStock,
        deepData: StockDeepFinancialData?,
        newsSummary: NewsSentimentSummary?
    ): String {
        val m = stock.metadata
        val fs = stock.fundamentalSummary
        val fm = fs.metrics
        fun pct(v: Double?): String = v?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "N/A"
        fun num(v: Double?, suffix: String = ""): String = v?.let { String.format(Locale.US, "%.2f%s", it, suffix) } ?: "N/A"

        val pnlLines = deepData?.pnlGrowthRows?.joinToString("\n") { row ->
            "- ${row.metricName}: QoQ=${pct(row.qoqPct)}, QOY=${pct(row.qoyPct)}, TTM_YoY=${pct(row.ttmYoyPct)}, 3Y_CAGR=${pct(row.cagr3YPct)}, 5Y_CAGR=${pct(row.cagr5YPct)}"
        } ?: "- Detailed statement series unavailable; use 16-point FS growth below."

        val om = deepData?.metrics
        val ratiosLine = if (om != null) {
            "OPM=${num(om.opmPct, "%")}, EBITDA=₹${om.ebitdaCr?.let { String.format(Locale.US, "%.0f Cr", it) } ?: "N/A"}, EBITDA%=${num(om.ebitdaMarginPct ?: fm.ebitdaMarginPct, "%")}, P/E=${num(om.peRatio, "x")}, P/B=${num(om.pbRatio, "x")}, ROE=${num(om.roePct, "%")}, ROCE=${num(om.rocePct, "%")}, D/E=${num(om.debtToEquity)}, EPS_TTM=₹${num(om.epsTtm)}, NPM=${num(om.npmPct, "%")}, EV/EBITDA=${num(om.evToEbitda, "x")}, CurrentRatio=${num(om.currentRatio)}, DivYield=${num(om.dividendYieldPct, "%")}"
        } else {
            "P/E=${num(fm.peRatio, "x")}, ROE=${num(fm.roePct, "%")}, ROIC=${num(fm.roicPct, "%")}, OPM=${num(fm.operatingMarginPct, "%")}, EBITDA%=${num(fm.ebitdaMarginPct, "%")}, NPM=${num(fm.netMarginPct, "%")}, D/E=${num(fm.debtToEquity)}"
        }

        val shLines = deepData?.shareholding?.rows?.joinToString(", ") { r ->
            "${r.holderGroup}: Latest=${num(r.latestPct, "%")}, Prev=${num(r.previousPct, "%")}, QoQ=${r.qoqChangePp?.let { String.format(Locale.US, "%+.2f pp", it) } ?: "N/A"}"
        } ?: "Shareholding unavailable"

        val nowSec = clockMillis() / 1000L
        val cutoff14dSec = nowSec - (14L * 86_400L)
        val freshArticles = newsSummary?.articles.orEmpty()
            .filter { art ->
                !com.example.domain.indicator.NewsSentimentAnalyzer.isNoiseHeadline(art.title) &&
                    (art.publishedAtSec <= 0L || art.publishedAtSec >= cutoff14dSec)
            }
            .sortedWith(
                compareByDescending<com.example.domain.model.StockNewsArticle> { it.publishedAtSec }
                    .thenBy { com.example.domain.indicator.NewsSentimentAnalyzer.catalystPriority(it.category, it.title) }
            )
            .take(5)

        val uScores = com.example.domain.indicator.UnifiedScoreEngine.resolve(
            com.example.domain.indicator.UnifiedScoreEngine.scores.value,
            m.symbol
        )
        val compactJsonSnapshot = buildString {
            append("{")
            append("\"symbol\":\"${m.ticker}\",")
            append("\"FS\":${uScores?.fsScore ?: fs.fundamentalScore},")
            append("\"MS\":${uScores?.msScore ?: "null"},")
            append("\"SS\":${uScores?.ssScore ?: "null"},")
            append("\"MAS\":${uScores?.masScore ?: "null"},")
            append("\"TS\":${uScores?.tsScore ?: stock.technicals.technicalScore},")
            append("\"RS\":${uScores?.rsScore ?: "null"},")
            append("\"TOT\":${uScores?.totalScore ?: "null"},")
            append("\"PE\":${(om?.peRatio ?: fm.peRatio.takeIf { it > 0.0 && it != 22.0 })?.let { String.format(Locale.US, "%.1f", it) } ?: "null"},")
            append("\"ROCE\":${(om?.rocePct ?: fm.roicPct)?.let { String.format(Locale.US, "%.1f", it) } ?: "null"},")
            append("\"QoQ\":${fm.qoqGrowthPct.takeIf { it.isFinite() && it != 0.0 }?.let { String.format(Locale.US, "%.1f", it) } ?: "null"},")
            append("\"YoY\":${fm.yoyGrowthPct.takeIf { it.isFinite() && it != 0.0 }?.let { String.format(Locale.US, "%.1f", it) } ?: "null"},")
            if (newsSummary != null && newsSummary.articles.isNotEmpty()) {
                append("\"sentiment\":{\"score\":${newsSummary.overallScore},\"B\":${newsSummary.bullishCount},\"N\":${newsSummary.neutralCount},\"S\":${newsSummary.bearishCount}}")
            } else {
                append("\"sentiment\":null")
            }
            append("}")
        }

        val newsLine = if (newsSummary != null && freshArticles.isNotEmpty()) {
            val headlines = freshArticles.joinToString("\n") { a ->
                "- [${a.sentiment.label} | ${a.category.ifBlank { a.publisher }}] ${a.title}"
            }
            "Recent News Sentiment (<=14d): ${newsSummary.overallSentiment.label} (Score ${newsSummary.overallScore}/100; B=${newsSummary.bullishCount}, N=${newsSummary.neutralCount}, S=${newsSummary.bearishCount})\n$headlines"
        } else {
            "Recent News Sentiment (<=14d): No recent verified headlines returned"
        }

        return """
            Perform a rigorous AI Fundamental Analysis for this Indian listed company using ONLY the verified metrics below. Any field marked N/A or null must be treated as undisclosed/unavailable and must NOT be guessed or invented.

            Compact Score & Valuation Snapshot (JSON):
            $compactJsonSnapshot

            Company: ${m.ticker} (${m.companyName}) | Exchange: ${m.exchange} | Sector: ${m.sector} | MCap: ₹${m.marketCapCr} Cr
            Current Price: ₹${String.format(Locale.US, "%.2f", stock.lastPrice)} (${String.format(Locale.US, "%+.2f%%", stock.changePercent)})
            Technical Score: ${stock.technicals.technicalScore}/100 (${stock.technicals.technicalRating.label})
            16-Point Fundamental Score: ${fs.fundamentalScore}/100 (${fs.fundamentalRating.label})

            P&L Growth Table:
            $pnlLines

            Key Financial Ratios:
            $ratiosLine

            Shareholding Pattern:
            $shLines

            $newsLine
        """.trimIndent()
    }

    private fun buildSwotPrompt(
        stock: IntradayStock,
        deepData: StockDeepFinancialData?,
        newsSummary: NewsSentimentSummary?,
        announcements: List<CorporateAnnouncement>
    ): String {
        val baseContext = buildFundamentalPrompt(stock, deepData, newsSummary)
        val m = stock.metadata
        val fs = stock.fundamentalSummary.metrics
        fun fmtOpt(v: Double?): String = v?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "N/A"
        val cutoff14dSec = (clockMillis() / 1000L) - (14L * 86_400L)
        val cleanAnnouncements = announcements
            .filter { ann ->
                !com.example.domain.indicator.NewsSentimentAnalyzer.isNoiseHeadline(ann.title) &&
                    (ann.publishedAtSec <= 0L || ann.publishedAtSec >= cutoff14dSec)
            }
            .sortedWith(
                compareByDescending<CorporateAnnouncement> { it.publishedAtSec }
                    .thenBy { com.example.domain.indicator.NewsSentimentAnalyzer.catalystPriority(it.category, it.title) }
            )
            .take(5)
        val announcementsText = if (cleanAnnouncements.isNotEmpty()) {
            cleanAnnouncements.joinToString("\n") { ann ->
                val dt = ann.dateText.ifBlank { "Recent" }
                "- [$dt | ${ann.exchange}] ${ann.title}"
            }
        } else {
            "- No material corporate announcements in the last 14 days."
        }
        val cleanHeadlines = newsSummary?.articles.orEmpty()
            .filter { art ->
                !com.example.domain.indicator.NewsSentimentAnalyzer.isNoiseHeadline(art.title) &&
                    (art.publishedAtSec <= 0L || art.publishedAtSec >= cutoff14dSec)
            }
            .sortedByDescending { it.publishedAtSec }
            .take(5)
        val headlinesText = if (cleanHeadlines.isNotEmpty()) {
            cleanHeadlines.joinToString("\n") { article ->
                "- [${article.sentiment.label} | ${article.publisher}] ${article.title}"
            }
        } else {
            "- No recent company news headlines returned in the last 14 days."
        }
        return """
            Generate a Trendlyne-style stock-specific SWOT Analysis (Strengths, Weaknesses, Opportunities, Threats) for ${m.ticker} (${m.companyName}).
            STRICT GROUNDING RULES:
            - Rely ONLY on the verified financial statements, ratios, shareholding pattern, technical positioning, corporate announcements, and news headlines provided below.
            - NEVER invent financial numbers, revenue figures, contracts, or unsupported claims.
            - If any data block is marked N/A or unavailable, clearly note that gap in dataLimitationsNote rather than guessing.
            - Keep each finding crisp, concrete, and specific to ${m.ticker} (${m.sector} sector).

            $baseContext

            52-Week Positioning & Technical Momentum:
            - 52W Low: ₹${String.format(Locale.US, "%.2f", stock.week52Low)} (+${String.format(Locale.US, "%.1f%%", stock.upFrom52WLowPercent)} above low)
            - 52W High: ₹${String.format(Locale.US, "%.2f", stock.week52High)} (${String.format(Locale.US, "%.1f%%", stock.downFrom52WHighPercent)} below high)
            - RSI(14): ${String.format(Locale.US, "%.1f", stock.technicals.rsi14)} | MACD: ${if (stock.technicals.isMacdBullish) "Bullish" else "Bearish"}
            - Quarterly & Annual Growth Snapshot: Sales TTM=${fmtOpt(fs.salesTtmGrowthPct)}, Profit TTM=${fmtOpt(fs.profitTtmGrowthPct)}, EPS TTM=${fmtOpt(fs.epsTtmGrowthPct)}, EBITDA TTM=${fmtOpt(fs.ebitdaTtmGrowthPct)}

            Exchange Corporate Announcements (<=14d):
            $announcementsText

            Recent Company News Headlines (<=14d):
            $headlinesText
        """.trimIndent()
    }

    private class FirebaseGeminiJsonCaller : GeminiJsonCaller {
        private val modelsByKey = HashMap<String, com.google.firebase.ai.GenerativeModel>(8)
        private val lock = Any()

        override suspend fun generateJson(
            modelName: String,
            systemPrompt: String,
            userPrompt: String,
            schema: Schema
        ): String {
            val promptRoleKey = when {
                systemPrompt === PORTFOLIO_SYSTEM_INSTRUCTION -> "portfolio"
                systemPrompt === FUNDAMENTAL_SYSTEM_INSTRUCTION -> "fundamental"
                systemPrompt === SWOT_SYSTEM_INSTRUCTION -> "swot"
                systemPrompt === QUICK_STOCK_SYSTEM_INSTRUCTION -> "quick_stock"
                else -> "stock"
            }
            val cacheKey = "$promptRoleKey:$modelName"
            val model = synchronized(lock) {
                modelsByKey.getOrPut(cacheKey) {
                    Firebase.ai.generativeModel(
                        modelName = modelName,
                        generationConfig = generationConfig {
                            responseMimeType = "application/json"
                            responseSchema = schema
                            temperature = 0.25f
                        },
                        systemInstruction = content { text(systemPrompt) }
                    )
                }
            }
            val response = model.generateContent(userPrompt)
            return response.text.orEmpty()
        }
    }

    private class QuotaCircuitOpenException(message: String) : IllegalStateException(message)

    companion object {
        private const val TAG = "PortfolioAiRepo"
        const val MODEL_NAME = "gemini-3.8-flash"
        const val PRIMARY_FREE_MODEL = "gemini-3.8-flash"
        const val FALLBACK_FREE_MODEL = "gemini-3.5-flash-lite"
        private const val AI_TIMEOUT_MS = 15_000L
        private const val TRANSIENT_RETRY_DELAY_MS = 900L
        private const val PRIMARY_COOLDOWN_MS = 120_000L
        private const val MAX_PORTFOLIO_ITEMS_IN_PROMPT = 25

        // Exponential backoff circuit breaker on HTTP 429 / QuotaExceededException:
        // 5 min -> 15 min -> 60 min -> 6 hours
        private val QUOTA_BACKOFF_SCHEDULE_MS = longArrayOf(
            5L * 60_000L,
            15L * 60_000L,
            60L * 60_000L,
            6L * 60L * 60_000L
        )

        @Volatile
        private var quotaCircuitOpenUntilMillis: Long = 0L

        @Volatile
        private var consecutiveQuotaHits: Int = 0

        @Synchronized
        fun quotaCooldownMessageOrNull(nowMillis: Long = System.currentTimeMillis()): String? {
            val remaining = remainingQuotaCooldownMillis(nowMillis)
            if (remaining <= 0L) return null
            val mins = ((remaining + 59_999L) / 60_000L).coerceAtLeast(1L)
            return "Gemini daily quota cooldown active (~$mins min remaining). Cached analyses remain available."
        }

        @Synchronized
        private fun remainingQuotaCooldownMillis(nowMillis: Long): Long {
            val openUntil = quotaCircuitOpenUntilMillis
            if (openUntil <= 0L) return 0L
            // Guard against synthetic test clocks jumping far behind wall clock
            val maxBackoff = QUOTA_BACKOFF_SCHEDULE_MS.last()
            if (openUntil - nowMillis > maxBackoff + 60_000L) {
                quotaCircuitOpenUntilMillis = 0L
                consecutiveQuotaHits = 0
                return 0L
            }
            return (openUntil - nowMillis).coerceAtLeast(0L)
        }

        @Synchronized
        private fun recordQuotaExhausted(nowMillis: Long) {
            val idx = consecutiveQuotaHits.coerceIn(0, QUOTA_BACKOFF_SCHEDULE_MS.lastIndex)
            val backoffMs = QUOTA_BACKOFF_SCHEDULE_MS[idx]
            consecutiveQuotaHits = (consecutiveQuotaHits + 1).coerceAtMost(QUOTA_BACKOFF_SCHEDULE_MS.size)
            quotaCircuitOpenUntilMillis = nowMillis + backoffMs
            Log.w(TAG, "Gemini quota exhausted (hit #$consecutiveQuotaHits); circuit breaker open for ${backoffMs / 60_000L}m")
        }

        @Synchronized
        private fun resetQuotaCircuit() {
            quotaCircuitOpenUntilMillis = 0L
            consecutiveQuotaHits = 0
        }

        private const val STOCK_SYSTEM_INSTRUCTION =
            "You are an equity research analyst for Indian NSE/BSE stocks. Provide concise, objective decision-support grounded strictly in the provided technical indicators (TS across 1m-Weekly, RSI, MACD, VWAP, Pivots), financial growth (Sales, Profit, EPS, EBITDA), Return Score (RS), Shareholding Score (SS), valuation, strengths, and risks. Always return an actionable rating in \"action\" (Strong Buy, Buy, Hold, Sell, or Strong Sell — never Neutral). Never fabricate numbers or provide guaranteed return claims."

        private const val PORTFOLIO_SYSTEM_INSTRUCTION =
            "You are an Indian equity portfolio analyst. Synthesize the portfolio's aggregate holdings, sector/cap allocation, multi-timeframe Technical Scores (TS), Fundamental Scores (FS), financial growth trends, strengths, and watchouts strictly from the supplied quantitative metrics."

        private const val FUNDAMENTAL_SYSTEM_INSTRUCTION =
            "You are a fundamental equity analyst evaluating Indian NSE/BSE companies. Identify key fundamental drivers, weaknesses, financial risks, and an overall assessment strictly from the supplied verified P&L growth table, financial ratios, 16-point FS score, shareholding pattern, and news sentiment. Never fabricate metrics marked N/A."

        private const val SWOT_SYSTEM_INSTRUCTION =
            "You are an Indian equity research analyst producing a structured Trendlyne-style SWOT Analysis (Strengths, Weaknesses, Opportunities, Threats) for NSE/BSE stocks. Base every finding strictly on the supplied verified financial statements, ratios, P&L growth, shareholding pattern, exchange announcements, and company news. Never invent figures or unsupported claims, and explicitly report data gaps when fields are N/A or unavailable."

        private const val QUICK_STOCK_SYSTEM_INSTRUCTION =
            "You are a concise Indian equity analyst. Return strictly 4 to 5 ultra-short bullets and an actionable verdict based ONLY on the supplied JSON metrics. Never invent numbers."
    }
}
