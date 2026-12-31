package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.domain.indicator.ScreenerCriteria
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.toCriteria
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalGrowthConditionRule
import com.example.domain.model.FundamentalGrowthMetric
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.PivotLevels
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import com.example.ui.screens.ScreenerScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.ScreenerUiState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenerSearchAndFundamentalGrowthTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleStock(
        ticker: String,
        companyName: String,
        sector: String = "IT",
        marketCapCr: Long = 50_000L,
        fundamentalScore: Int = 82,
        changePercent: Double = 1.5,
        metrics: FundamentalMetrics
    ): IntradayStock {
        val rating = when {
            fundamentalScore >= 75 -> ScoreRating.STRONG_BUY
            fundamentalScore >= 60 -> ScoreRating.BUY
            fundamentalScore >= 41 -> ScoreRating.NEUTRAL
            else -> ScoreRating.SELL
        }
        return IntradayStock(
            metadata = StockMetadata(
                symbol = "$ticker.NS",
                ticker = ticker,
                companyName = companyName,
                sector = sector,
                marketCapCategory = MarketCapCategory.LARGE,
                marketCapCr = marketCapCr,
                fundamentals = metrics,
                exchange = "NSE"
            ),
            lastPrice = 1000.0,
            previousClose = 985.0,
            openPrice = 990.0,
            dayHigh = 1010.0,
            dayLow = 980.0,
            week52High = 1200.0,
            week52Low = 700.0,
            volume = 1_500_000L,
            weekAvgVolume = 1_000_000L,
            volumeVsWeekAvgPercent = 50.0,
            downFrom52WHighPercent = -16.6,
            upFrom52WLowPercent = 42.8,
            change = 15.0,
            changePercent = changePercent,
            candles = emptyList(),
            technicals = TechnicalSummary(
                rsi14 = 58.0,
                macdLine = 1.2,
                macdSignal = 0.8,
                macdHistogram = 0.4,
                isMacdBullish = true,
                vwap = 995.0,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.5,
                pivots = PivotLevels(995.0, 1010.0, 1025.0, 980.0, 965.0),
                primarySignal = IntradaySignal.VWAP_BREAKOUT,
                technicalScore = 72,
                technicalRating = ScoreRating.BUY
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = metrics,
                fundamentalScore = fundamentalScore,
                fundamentalRating = rating
            ),
            lastUpdatedMillis = 1_760_000_000_000L
        )
    }

    @Test
    fun searchMatchesStockSymbolsNamesMultiWordAndRanksExactTickerFirst() {
        val dummyMetrics = FundamentalMetrics(0.0, 0.0, 0.0, 0.0, 20.0, 15.0)
        val stocks = listOf(
            sampleStock("PFIZER", "PFIZER LIMITED", sector = "Pharma", changePercent = 5.0, metrics = dummyMetrics),
            sampleStock("TATAMOTORS", "Tata Motors Limited", sector = "Auto", changePercent = 1.0, metrics = dummyMetrics),
            sampleStock("TATAPOWER", "Tata Power Company Limited", sector = "Energy", changePercent = 3.0, metrics = dummyMetrics),
            sampleStock("TATA", "Tata Consumer Products", sector = "FMCG", changePercent = 0.2, metrics = dummyMetrics),
            sampleStock("HDFCBANK", "HDFC Bank Limited", sector = "Banking", changePercent = 2.0, metrics = dummyMetrics)
        )

        // Searching "a" must NOT match PFIZER just because its sector is "Pharma"
        val matchA = ScreenerEvaluator.filterAndSort(stocks, ScreenerCriteria(query = "a"))
            .map { it.metadata.ticker }
        assertFalse("Sector name should not pollute stock symbol/name search", "PFIZER" in matchA)
        assertTrue("TATAMOTORS" in matchA)
        assertTrue("HDFCBANK" in matchA)

        // Exact ticker "TATA" ranks ahead of prefix matches "TATAPOWER" and "TATAMOTORS"
        val matchTata = ScreenerEvaluator.filterAndSort(stocks, ScreenerCriteria(query = "tata"))
            .map { it.metadata.ticker }
        assertEquals(listOf("TATA", "TATAPOWER", "TATAMOTORS"), matchTata)

        // Multi-word company name search matches accurately
        val matchMultiWord = ScreenerEvaluator.filterAndSort(stocks, ScreenerCriteria(query = "hdfc bank"))
            .map { it.metadata.ticker }
        assertEquals(listOf("HDFCBANK"), matchMultiWord)

        // Full exchange symbol search works
        val matchFullSymbol = ScreenerEvaluator.filterAndSort(stocks, ScreenerCriteria(query = "TATAMOTORS.NS"))
            .map { it.metadata.ticker }
        assertEquals(listOf("TATAMOTORS"), matchFullSymbol)
    }

    @Test
    fun fundamentalGrowthDistinguishesUnavailableNullDataFromZeroGrowth() {
        // Stock with unavailable (null) genuine fields MUST NOT use legacy synthetic fallback values (8.0)
        val unavailableMetrics = FundamentalMetrics(
            qoqGrowthPct = 8.0,
            qoqYoyGrowthPct = 8.0,
            ttmGrowthPct = 8.0,
            yoyGrowthPct = 8.0,
            peRatio = 22.0,
            roePct = 14.0,
            salesQoqGrowthPct = null,
            profitQoqGrowthPct = null,
            epsQoqGrowthPct = null,
            ebitdaQoqGrowthPct = null,
            salesQoqYoyGrowthPct = null,
            profitQoqYoyGrowthPct = null,
            epsQoqYoyGrowthPct = null,
            ebitdaQoqYoyGrowthPct = null,
            salesTtmGrowthPct = null,
            profitTtmGrowthPct = null,
            epsTtmGrowthPct = null,
            ebitdaTtmGrowthPct = null,
            salesYoyGrowthPct = null,
            profitYoyGrowthPct = null,
            epsYoyGrowthPct = null,
            ebitdaYoyGrowthPct = null
        )
        val zeroMetrics = unavailableMetrics.copy(
            salesQoqGrowthPct = 0.0,
            profitQoqGrowthPct = 0.0
        )

        assertNull(
            "Unavailable QoQ data must resolve to null (not 0.0 or synthetic 8.0)",
            ScreenerEvaluator.resolveGenuineGrowthPercent(unavailableMetrics, FundamentalGrowthMetric.QOQ)
        )
        val resolvedZero = ScreenerEvaluator.resolveGenuineGrowthPercent(zeroMetrics, FundamentalGrowthMetric.QOQ)
        assertNotNull("Genuine 0.0% growth must be preserved as numeric 0.0", resolvedZero)
        assertEquals(0.0, resolvedZero!!, 0.0001)

        val unavailableStock = sampleStock("NODATA", "No Financial Data Ltd", metrics = unavailableMetrics)
        val zeroStock = sampleStock("ZEROGROW", "Zero Growth Ltd", metrics = zeroMetrics)

        val ruleGt1 = FundamentalGrowthConditionRule("r1", FundamentalGrowthMetric.QOQ, minGrowthPercent = 1.0, enabled = true)
        val ruleGtNeg1 = FundamentalGrowthConditionRule("r2", FundamentalGrowthMetric.QOQ, minGrowthPercent = -1.0, enabled = true)

        assertFalse(ScreenerEvaluator.evaluateFundamentalGrowthRule(unavailableStock, ruleGt1))
        assertFalse(
            "Unavailable data must fail even against negative threshold (distinct from 0%)",
            ScreenerEvaluator.evaluateFundamentalGrowthRule(unavailableStock, ruleGtNeg1)
        )
        assertFalse("0% growth is not > 1%", ScreenerEvaluator.evaluateFundamentalGrowthRule(zeroStock, ruleGt1))
        assertTrue("Genuine 0% growth IS > -1%", ScreenerEvaluator.evaluateFundamentalGrowthRule(zeroStock, ruleGtNeg1))
    }

    @Test
    fun fundamentalGrowthFiltersCombineWithAndAnyAndAtLeastNLogic() {
        val stockAllFour = sampleStock(
            ticker = "ALL4",
            companyName = "All Four Strong Ltd",
            metrics = FundamentalMetrics(
                qoqGrowthPct = 12.0, qoqYoyGrowthPct = 20.0, ttmGrowthPct = 18.0, yoyGrowthPct = 16.0,
                peRatio = 25.0, roePct = 20.0,
                salesQoqGrowthPct = 12.0, salesQoqYoyGrowthPct = 22.0, salesTtmGrowthPct = 19.0, salesYoyGrowthPct = 17.0
            )
        )
        val stockTwoOfFour = sampleStock(
            ticker = "TWO4",
            companyName = "Two Of Four Ltd",
            metrics = FundamentalMetrics(
                qoqGrowthPct = 15.0, qoqYoyGrowthPct = 14.0, ttmGrowthPct = 2.0, yoyGrowthPct = 1.0,
                peRatio = 25.0, roePct = 18.0,
                salesQoqGrowthPct = 15.0, salesQoqYoyGrowthPct = 14.0, salesTtmGrowthPct = 2.0, salesYoyGrowthPct = 1.0
            )
        )
        val stockOneOfFour = sampleStock(
            ticker = "ONE4",
            companyName = "One Of Four Ltd",
            metrics = FundamentalMetrics(
                qoqGrowthPct = 1.0, qoqYoyGrowthPct = 1.0, ttmGrowthPct = 25.0, yoyGrowthPct = 1.0,
                peRatio = 25.0, roePct = 15.0,
                salesQoqGrowthPct = 1.0, salesQoqYoyGrowthPct = 1.0, salesTtmGrowthPct = 25.0, salesYoyGrowthPct = 1.0
            )
        )
        val universe = listOf(stockAllFour, stockTwoOfFour, stockOneOfFour)

        val fourRules = listOf(
            FundamentalGrowthConditionRule("fg_qoq", FundamentalGrowthMetric.QOQ, minGrowthPercent = 10.0, enabled = true),
            FundamentalGrowthConditionRule("fg_qoq_yoy", FundamentalGrowthMetric.QOQ_YOY, minGrowthPercent = 10.0, enabled = true),
            FundamentalGrowthConditionRule("fg_ttm", FundamentalGrowthMetric.TTM, minGrowthPercent = 10.0, enabled = true),
            FundamentalGrowthConditionRule("fg_yoy", FundamentalGrowthMetric.YOY, minGrowthPercent = 10.0, enabled = true)
        )

        val baseConfig = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            fundamentalScoreEnabled = true,
            fundamentalTiers = emptyList(),
            fundamentalGrowthRules = fourRules
        )

        // AND (ALL 4) -> only ALL4 passes
        val allResult = ScreenerEvaluator.filterAndSort(
            universe,
            ScreenerCriteria(conditionConfig = baseConfig.copy(fundamentalGrowthMatchMode = ConditionMatchMode.ALL))
        ).map { it.metadata.ticker }
        assertEquals(listOf("ALL4"), allResult)

        // ANY 2 of 4 -> ALL4 and TWO4 pass
        val any2Result = ScreenerEvaluator.filterAndSort(
            universe,
            ScreenerCriteria(
                conditionConfig = baseConfig.copy(
                    fundamentalGrowthMatchMode = ConditionMatchMode.AT_LEAST_N,
                    fundamentalGrowthMinMatchCount = 2
                )
            )
        ).map { it.metadata.ticker }.toSet()
        assertEquals(setOf("ALL4", "TWO4"), any2Result)

        // ANY 1 -> all 3 pass
        val any1Result = ScreenerEvaluator.filterAndSort(
            universe,
            ScreenerCriteria(conditionConfig = baseConfig.copy(fundamentalGrowthMatchMode = ConditionMatchMode.ANY))
        ).map { it.metadata.ticker }.toSet()
        assertEquals(setOf("ALL4", "TWO4", "ONE4"), any1Result)

        // Dynamic threshold change: lowering YoY/TTM to > 1% allows TWO4 to match ANY 3 (QoQ 15, QOQ 14, TTM 2)
        val dynamicRules = fourRules.map {
            if (it.metric == FundamentalGrowthMetric.TTM) it.copy(minGrowthPercent = 1.0) else it
        }
        val any3Dynamic = ScreenerEvaluator.filterAndSort(
            universe,
            ScreenerCriteria(
                conditionConfig = baseConfig.copy(
                    fundamentalGrowthRules = dynamicRules,
                    fundamentalGrowthMatchMode = ConditionMatchMode.AT_LEAST_N,
                    fundamentalGrowthMinMatchCount = 3
                )
            )
        ).map { it.metadata.ticker }.toSet()
        assertEquals(setOf("ALL4", "TWO4"), any3Dynamic)
    }

    @Test
    fun savingAndLoadingFundamentalGrowthScreenerPreservesAllConditions() {
        val originalConfig = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = true,
            marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
            fundamentalScoreEnabled = true,
            fundamentalScoreJoin = ConditionLogic.AND,
            fundamentalTiers = listOf(FundamentalQualityTier.VERY_GOOD, FundamentalQualityTier.EXCELLENT),
            fundamentalGrowthRules = listOf(
                FundamentalGrowthConditionRule("fg_qoq", FundamentalGrowthMetric.QOQ, minGrowthPercent = 3.0, enabled = true),
                FundamentalGrowthConditionRule("fg_qoq_yoy", FundamentalGrowthMetric.QOQ_YOY, minGrowthPercent = 12.5, enabled = true),
                FundamentalGrowthConditionRule("fg_ttm", FundamentalGrowthMetric.TTM, minGrowthPercent = 15.0, enabled = true),
                FundamentalGrowthConditionRule("fg_yoy", FundamentalGrowthMetric.YOY, minGrowthPercent = 20.0, enabled = false)
            ),
            fundamentalGrowthMatchMode = ConditionMatchMode.AT_LEAST_N,
            fundamentalGrowthMinMatchCount = 2
        )

        val originalCriteria = ScreenerCriteria(conditionConfig = originalConfig)
        val saved = originalCriteria.toSavedScreener(
            id = "custom_growth_1",
            name = "High Growth FS",
            createdAtMillis = 1_760_000_000_000L
        )

        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val encoded = json.encodeToString(SavedScreener.serializer(), saved)
        val decoded = json.decodeFromString(SavedScreener.serializer(), encoded)
        val restored = decoded.toCriteria()

        assertEquals(originalConfig.fundamentalGrowthRules, restored.conditionConfig.fundamentalGrowthRules)
        assertEquals(ConditionMatchMode.AT_LEAST_N, restored.conditionConfig.fundamentalGrowthMatchMode)
        assertEquals(2, restored.conditionConfig.fundamentalGrowthMinMatchCount)
        assertEquals(originalConfig.fundamentalTiers, restored.conditionConfig.fundamentalTiers)
    }

    @Test
    fun screenerSearchUiCapturesEveryTypedCharacterAndFiltersAccurately() {
        val metrics = FundamentalMetrics(10.0, 15.0, 15.0, 14.0, 22.0, 18.0)
        val stocks = listOf(
            sampleStock("RELIANCE", "Reliance Industries Limited", sector = "Energy", metrics = metrics),
            sampleStock("HDFCBANK", "HDFC Bank Limited", sector = "Banking", metrics = metrics),
            sampleStock("TCS", "Tata Consultancy Services", sector = "IT", metrics = metrics)
        )

        var currentCriteria by mutableStateOf(ScreenerCriteria(marketCapMin = MarketCapMinFilter.ALL))
        val observedQueries = mutableListOf<String>()

        composeTestRule.setContent {
            val filtered = ScreenerEvaluator.filterAndSort(stocks, currentCriteria)
            IntradayPulseTheme(darkTheme = false) {
                ScreenerScreen(
                    uiState = ScreenerUiState(
                        isLoading = false,
                        allStocks = stocks,
                        filteredStocks = filtered,
                        filters = currentCriteria
                    ),
                    isDarkTheme = false,
                    onToggleTheme = {},
                    onRefresh = {},
                    onToggleAutoLive = {},
                    onClearActionFeedback = {},
                    onSetViewMode = {},
                    onSelectTimeframe = {},
                    onToggleConditionLogic = {},
                    onSelectConditionLogic = {},
                    onToggleMin1000Cr = {},
                    onSelectMarketCapMin = {},
                    onQueryChange = { q ->
                        observedQueries.add(q)
                        currentCriteria = currentCriteria.copy(query = q)
                    },
                    onToggleCap = {},
                    onToggleSector = {},
                    onToggleRsi = {},
                    onToggleMacd = {},
                    onToggleChange = {},
                    onToggleVolWeekAvg = {},
                    onToggle52WHigh = {},
                    onToggle52WLow = {},
                    onToggleTsRating = {},
                    onToggleFsRating = {},
                    onSelectSort = {},
                    onClearFilters = {},
                    onResetConditionConfig = {},
                    onUpdateConditionConfig = {},
                    onSelectScreenerTab = {},
                    onSaveActiveScreener = {},
                    onSaveAsNewScreener = { _, _ -> },
                    onApplySavedScreener = {},
                    onDeleteSavedScreener = {},
                    onToggleWatchlist = {},
                    onStockClick = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("screener_search_input").performClick()
        composeTestRule.onNodeWithTag("screener_search_input").performTextInput("Reliance")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("screener_search_input").assertTextContains("Reliance")
        assertEquals("Reliance", currentCriteria.query)
        composeTestRule.onNodeWithTag("stock_card_RELIANCE").assertIsDisplayed()

        // Clear search button resets query cleanly
        composeTestRule.onNodeWithTag("screener_search_clear").performClick()
        composeTestRule.waitForIdle()
        assertEquals("", currentCriteria.query)
        composeTestRule.onNodeWithTag("stock_card_HDFCBANK").assertIsDisplayed()
    }
}
