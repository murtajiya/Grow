package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.FinancialMetricGrowth
import com.example.data.model.FundamentalData
import com.example.data.model.IndicatorRating
import com.example.data.model.Stock
import com.example.data.network.FinancialDataParser
import com.example.data.network.FinancialFundamentalService
import com.example.data.network.TechnicalAnalysisEngine
import com.example.ui.components.FundamentalScoreCard
import com.example.ui.components.GrowwChartAnalysisCard
import com.example.ui.components.TradingViewTechnicalRatingCard
import com.example.ui.theme.IntradayPulseTheme
import com.example.util.GrowthCellValue
import com.example.util.GrowthValueState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ShareholdingAndCompactDetailCardsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun testParseScreenerHtmlExtractsQuarterlyShareholdingAndPrevQuarter() {
        val html = """
            <html>
              <body>
                <section id="quarters">
                  <table>
                    <thead><tr><th></th><th>Dec 2025</th><th>Mar 2026</th></tr></thead>
                    <tbody>
                      <tr><td>Sales</td><td>1000</td><td>1150</td></tr>
                      <tr><td>Operating Profit</td><td>200</td><td>240</td></tr>
                      <tr><td>Net Profit</td><td>120</td><td>150</td></tr>
                    </tbody>
                  </table>
                </section>
                <section id="profit-loss">
                  <table>
                    <thead><tr><th></th><th>Mar 2025</th><th>Mar 2026</th><th>TTM</th></tr></thead>
                    <tbody>
                      <tr><td>Sales</td><td>4000</td><td>4500</td><td>4650</td></tr>
                      <tr><td>Operating Profit</td><td>750</td><td>900</td><td>940</td></tr>
                      <tr><td>Net Profit</td><td>420</td><td>520</td><td>550</td></tr>
                    </tbody>
                  </table>
                </section>
                <section id="shareholding">
                  <div id="quarterly-shp">
                    <table>
                      <thead>
                        <tr><th></th><th>Sep 2025</th><th>Dec 2025</th><th>Mar 2026</th></tr>
                      </thead>
                      <tbody>
                        <tr><td>Promoters +</td><td>46.10%</td><td>46.23%</td><td>46.93%</td></tr>
                        <tr><td>FIIs +</td><td>11.20%</td><td>11.80%</td><td>11.45%</td></tr>
                        <tr><td>DIIs +</td><td>6.00%</td><td>6.40%</td><td>6.40%</td></tr>
                        <tr><td>Public +</td><td>36.70%</td><td>35.57%</td><td>35.22%</td></tr>
                      </tbody>
                    </table>
                  </div>
                  <div id="yearly-shp">
                    <table>
                      <thead><tr><th></th><th>Mar 2024</th><th>Mar 2025</th></tr></thead>
                      <tbody>
                        <tr><td>Promoters +</td><td>40.00%</td><td>42.00%</td></tr>
                      </tbody>
                    </table>
                  </div>
                </section>
              </body>
            </html>
        """.trimIndent()

        val stmt = FinancialDataParser.parseScreenerHtmlResponse(html)
        assertNotNull(stmt)
        assertEquals(46.93, stmt!!.promoterHolding!!, 0.001)
        assertEquals(46.23, stmt.promoterPrevHolding!!, 0.001)
        assertEquals(11.45, stmt.fiiHolding!!, 0.001)
        assertEquals(11.80, stmt.fiiPrevHolding!!, 0.001)
        assertEquals(6.40, stmt.diiHolding!!, 0.001)
        assertEquals(6.40, stmt.diiPrevHolding!!, 0.001)
        assertEquals(35.22, stmt.publicHolding!!, 0.001)
        assertEquals(35.57, stmt.publicPrevHolding!!, 0.001)
        assertEquals("Mar 2026", stmt.shareholdingCurrQuarter)
        assertEquals("Dec 2025", stmt.shareholdingPrevQuarter)

        val fund = FinancialFundamentalService.buildFundamentalDataFromStatement("MANINDS", stmt)
        assertEquals(46.93, fund.promoterHolding!!, 0.001)
        assertEquals(46.23, fund.promoterPrevHolding!!, 0.001)
        assertEquals(11.45, fund.fiiHolding!!, 0.001)
        assertEquals(11.80, fund.fiiPrevHolding!!, 0.001)
    }

    @Test
    fun testParseScreenerHtmlLeavesPrevQuarterNullWhenSingleQuarter() {
        val html = """
            <html>
              <body>
                <section id="quarters">
                  <table>
                    <thead><tr><th></th><th>Mar 2026</th></tr></thead>
                    <tbody>
                      <tr><td>Sales</td><td>1000</td></tr>
                      <tr><td>Net Profit</td><td>100</td></tr>
                    </tbody>
                  </table>
                </section>
                <section id="shareholding">
                  <table>
                    <thead><tr><th></th><th>Mar 2026</th></tr></thead>
                    <tbody>
                      <tr><td>Promoters +</td><td>50.15%</td></tr>
                    </tbody>
                  </table>
                </section>
              </body>
            </html>
        """.trimIndent()

        val stmt = FinancialDataParser.parseScreenerHtmlResponse(html)
        assertNotNull(stmt)
        assertEquals(50.15, stmt!!.promoterHolding!!, 0.001)
        assertNull(stmt.promoterPrevHolding)
        assertNull(stmt.fiiHolding)
        assertNull(stmt.fiiPrevHolding)
    }

    @Test
    fun testFundamentalScoreCardDisplaysQuarterlyShareholdingChanges() {
        val fund = FundamentalData(
            overallScore = 76,
            growthClassification = "Positive Growth",
            reportingPeriod = "Mar 2026 • TTM",
            promoterHolding = 46.93,
            promoterPrevHolding = 46.23,
            fiiHolding = 11.45,
            fiiPrevHolding = 11.80,
            diiHolding = 6.40,
            diiPrevHolding = null,
            publicHolding = 35.22,
            publicPrevHolding = 35.22,
            shareholdingCurrQuarter = "Mar 2026",
            shareholdingPrevQuarter = "Dec 2025",
            isVerified = true
        )

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    FundamentalScoreCard(fundamentals = fund)
                }
            }
        }

        composeRule.onNodeWithTag("shareholding_pattern_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("shareholding_pattern_table").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("shareholding_row_promoter").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("shareholding_row_fii").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("shareholding_row_dii").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("shareholding_row_public").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("46.93%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("46.23%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("▲ +0.70 pp").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("11.45%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("11.80%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("▼ -0.35 pp").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("0.00 pp").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodes(
            hasText("N/A", substring = false) and hasAnyAncestor(hasTestTag("shareholding_row_dii"))
        ).assertCountEquals(2)
    }

    @Test
    fun testTradingViewTechnicalRatingCardRendersCompactLayout() {
        val stock = Stock(
            symbol = "MANINDS",
            name = "Man Industries (India) Limited",
            price = 788.5,
            change = 31.9,
            changePercent = 4.22,
            volume = 2_400_000L,
            avgVolume = 1_100_000L,
            rVol = 2.18,
            high52W = 820.0,
            low52W = 410.0,
            dayHigh = 795.0,
            dayLow = 755.0,
            open = 758.0,
            prevClose = 756.6,
            sector = "Metals",
            marketCapCategory = "Small Cap",
            rsi = 64.0,
            macdSignal = "Bullish Crossover",
            ema20 = 760.0,
            ema50 = 740.0,
            ema200 = 690.0,
            vwap = 772.0,
            supertrendSignal = "BUY",
            technicalRating = "Strong Buy",
            triggeredCondition = "ORB Breakout"
        )

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                TradingViewTechnicalRatingCard(stock = stock)
            }
        }

        composeRule.onNodeWithText("TECHNICAL ANALYSIS SCORE").assertIsDisplayed()
        composeRule.onNodeWithText("OSCILLATORS (9)").assertIsDisplayed()
        composeRule.onNodeWithText("MOVING AVERAGES (12)").assertIsDisplayed()
    }

    @Test
    fun testParseScreenerHtmlWithTabButtonsBeforeQuarterlyShp() {
        val realStyleHtml = """
            <html>
              <body>
                <section id="quarters">
                  <table>
                    <thead><tr><th></th><th>Jun 2026</th><th>Sep 2026</th></tr></thead>
                    <tbody>
                      <tr><td>Sales</td><td>1000</td><td>1150</td></tr>
                      <tr><td>Operating Profit</td><td>200</td><td>240</td></tr>
                      <tr><td>Net Profit</td><td>120</td><td>150</td></tr>
                    </tbody>
                  </table>
                </section>
                <section id="profit-loss">
                  <table>
                    <thead><tr><th></th><th>Mar 2025</th><th>Mar 2026</th><th>TTM</th></tr></thead>
                    <tbody>
                      <tr><td>Sales</td><td>4000</td><td>4500</td><td>4650</td></tr>
                      <tr><td>Operating Profit</td><td>750</td><td>900</td><td>940</td></tr>
                      <tr><td>Net Profit</td><td>420</td><td>520</td><td>550</td></tr>
                    </tbody>
                  </table>
                </section>
                <section id="shareholding" class="card card-large">
                  <div class="options small margin-0">
                    <button class="active" data-tab-id="quarterly-shp" type="button">Quarterly</button>
                    <button data-tab-id="yearly-shp" type="button">Yearly</button>
                  </div>
                  <div id="quarterly-shp">
                    <table class="data-table">
                      <thead>
                        <tr><th></th><th data-date-key="2026-06-30">Jun 2026</th><th data-date-key="2026-09-30">Sep 2026</th></tr>
                      </thead>
                      <tbody>
                        <tr class="stripe"><td class="text"><button>Promoters&nbsp;<span class="blue-icon">+</span></button></td><td>43.21%</td><td>43.55%</td></tr>
                        <tr class=""><td class="text"><button>FIIs&nbsp;<span class="blue-icon">+</span></button></td><td>2.87%</td><td>3.49%</td></tr>
                        <tr class="stripe"><td class="text"><button>DIIs&nbsp;<span class="blue-icon">+</span></button></td><td>1.43%</td><td>1.17%</td></tr>
                        <tr class=""><td class="text"><button>Public&nbsp;<span class="blue-icon">+</span></button></td><td>52.48%</td><td>51.79%</td></tr>
                        <tr class="sub"><td class="text">No. of Shareholders</td><td>49,144</td><td>58,731</td></tr>
                      </tbody>
                    </table>
                  </div>
                  <div id="yearly-shp" class="hidden">
                    <table class="data-table">
                      <thead><tr><th></th><th>Mar 2026</th></tr></thead>
                      <tbody><tr><td>Promoters +</td><td>40.00%</td></tr></tbody>
                    </table>
                  </div>
                </section>
              </body>
            </html>
        """.trimIndent()

        val stmt = FinancialDataParser.parseScreenerHtmlResponse(realStyleHtml)
        assertNotNull(stmt)
        assertEquals(43.55, stmt!!.promoterHolding!!, 0.001)
        assertEquals(43.21, stmt.promoterPrevHolding!!, 0.001)
        assertEquals(3.49, stmt.fiiHolding!!, 0.001)
        assertEquals(2.87, stmt.fiiPrevHolding!!, 0.001)
        assertEquals(1.17, stmt.diiHolding!!, 0.001)
        assertEquals(1.43, stmt.diiPrevHolding!!, 0.001)
        assertEquals(51.79, stmt.publicHolding!!, 0.001)
        assertEquals(52.48, stmt.publicPrevHolding!!, 0.001)
        assertEquals("Sep 2026", stmt.shareholdingCurrQuarter)
        assertEquals("Jun 2026", stmt.shareholdingPrevQuarter)
    }

    @Test
    fun testFundamentalScoreCardOmitsPointBadgesAndKeepsSixteenPointSummary() {
        fun pos(v: Double) = GrowthCellValue(
            displayText = "+${String.format(java.util.Locale.US, "%.1f", v)}%",
            rawPercentage = v,
            state = GrowthValueState.POSITIVE
        )
        val breakdown = listOf(
            FinancialMetricGrowth("Revenue", pos(14.9), pos(45.1), pos(20.6), pos(1.7)),
            FinancialMetricGrowth("Operating Profit", pos(28.7), pos(52.1), pos(60.8), pos(30.7)),
            FinancialMetricGrowth("PAT", pos(34.4), pos(121.6), pos(49.1), pos(11.1)),
            FinancialMetricGrowth(
                "Diluted EPS",
                pos(33.5),
                pos(121.7),
                pos(33.8),
                GrowthCellValue(displayText = "-3.9%", rawPercentage = -3.9, state = GrowthValueState.NEGATIVE)
            )
        )
        val fund = FundamentalData(
            overallScore = 82,
            growthClassification = "Strong Growth",
            reportingPeriod = "Sep 2026 • TTM",
            growthBreakdown = breakdown,
            promoterHolding = 43.21,
            promoterPrevHolding = 43.21,
            fiiHolding = 3.49,
            fiiPrevHolding = 2.87,
            diiHolding = 1.17,
            diiPrevHolding = 1.43,
            publicHolding = 52.12,
            publicPrevHolding = 52.48,
            shareholdingCurrQuarter = "Sep 2026",
            shareholdingPrevQuarter = "Jun 2026",
            isVerified = true
        )

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    FundamentalScoreCard(fundamentals = fund)
                }
            }
        }

        // Per-cell "0 pt" / "1 pt" badges must be removed
        composeRule.onAllNodes(hasText("0 pt", substring = false)).assertCountEquals(0)
        composeRule.onAllNodes(hasText("1 pt", substring = false)).assertCountEquals(0)

        // Overall 16-POINT FS SCORE summary and horizontal subscores row must remain intact
        composeRule.onNodeWithText("16-POINT FS SCORE:", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("fs_subscores_row").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Quarterly: 8/8", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("TTM / Annual: 6/8", substring = false).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun testGrowwChartAnalysisCardRendersCompact() {
        val analysis = TechnicalAnalysisEngine.GrowwChartAnalysis(
            timeframe = "1D",
            score100 = 72,
            verdict = "BUY",
            periodSummary = TechnicalAnalysisEngine.PeriodReturnSummary(
                latestPrice = 788.5,
                basePrice = 750.0,
                changeAbs = 38.5,
                changePercent = 5.13,
                periodHigh = 810.0,
                periodLow = 740.0
            ),
            sma20 = 765.0,
            sma50 = 745.0,
            ema20 = 760.0,
            ema50 = 742.0,
            vwap = 772.0,
            rsi14 = 61.4,
            macdLine = 4.20,
            macdSignal = 3.10,
            macdHistogram = 1.10,
            supportLevel = 740.0,
            resistanceLevel = 810.0,
            signals = listOf(
                IndicatorRating("RSI (14)", "61.4", "BUY"),
                IndicatorRating("MACD", "+4.20", "BUY"),
                IndicatorRating("VWAP", "₹772.0", "BUY"),
                IndicatorRating("EMA 20", "₹760.0", "BUY")
            )
        )

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                GrowwChartAnalysisCard(
                    analysis = analysis,
                    userHorizontalLevels = emptyList(),
                    hasCandleData = true
                )
            }
        }

        composeRule.onNodeWithTag("groww_technical_analysis_card").assertIsDisplayed()
        composeRule.onNodeWithText("TECHNICAL CHART ANALYSIS (1D)").assertIsDisplayed()
        composeRule.onNodeWithText("BUY • 72/100").assertIsDisplayed()
    }
}
