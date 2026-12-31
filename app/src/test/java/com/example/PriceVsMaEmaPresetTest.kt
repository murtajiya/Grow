package com.example

import com.example.data.repository.TechnicalScoreHub
import com.example.domain.indicator.MultiTimeframeTechnicalCalculator
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.MovingAverageType
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceMaComparisonOperator
import com.example.domain.model.PriceMaOperand
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.RuleComparisonOperator
import com.example.domain.model.StockMetadata
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceVsMaEmaPresetTest {

    @After
    fun tearDown() {
        TechnicalScoreHub.clearEmaCacheForTest()
    }

    private fun buildDailyCandles(count: Int, startPrice: Double = 100.0, step: Double = 1.0): List<OhlcCandle> {
        val baseTs = 1798000000L
        return (0 until count).map { i ->
            val close = startPrice + i * step
            OhlcCandle(
                timestampSec = baseTs + i * 86_400L,
                open = close - 0.5,
                high = close + 1.0,
                low = close - 1.0,
                close = close,
                volume = 1000L
            )
        }
    }

    private fun testStock(
        symbol: String,
        name: String,
        price: Double,
        candlesByTimeframe: Map<ChartTimeframe, List<OhlcCandle>> = emptyMap()
    ): IntradayStock {
        val metrics = com.example.domain.model.FundamentalMetrics(0.0, 0.0, 0.0, 0.0, peRatio = 20.0, roePct = 15.0)
        return IntradayStock(
            metadata = StockMetadata(
                symbol = symbol,
                ticker = symbol.substringBefore('.'),
                companyName = name,
                sector = "Equity",
                marketCapCategory = com.example.domain.model.MarketCapCategory.LARGE,
                marketCapCr = 50_000L,
                fundamentals = metrics
            ),
            lastPrice = price,
            previousClose = price,
            openPrice = price,
            dayHigh = price,
            dayLow = price,
            week52High = price,
            week52Low = price,
            volume = 100_000L,
            weekAvgVolume = 100_000L,
            volumeVsWeekAvgPercent = 0.0,
            downFrom52WHighPercent = 0.0,
            upFrom52WLowPercent = 0.0,
            change = 0.0,
            changePercent = 0.0,
            candles = emptyList(),
            technicals = com.example.domain.model.TechnicalSummary(
                rsi14 = 50.0,
                macdLine = 0.0,
                macdSignal = 0.0,
                macdHistogram = 0.0,
                isMacdBullish = false,
                vwap = price,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.0,
                pivots = com.example.domain.model.PivotLevels(price, price, price, price, price),
                primarySignal = com.example.domain.model.IntradaySignal.CONSOLIDATING,
                technicalScore = 50,
                technicalRating = com.example.domain.model.ScoreRating.NEUTRAL
            ),
            fundamentalSummary = com.example.domain.model.FundamentalSummary(
                metrics = metrics,
                fundamentalScore = 50,
                fundamentalRating = com.example.domain.model.ScoreRating.NEUTRAL
            ),
            lastUpdatedMillis = 0L,
            candlesByTimeframe = candlesByTimeframe
        )
    }

    @Test
    fun `evaluates Close vs EMA using exact TechnicalScoreHub cached value and all 4 operators`() {
        TechnicalScoreHub.putEmaValuesForTest(
            symbol = "RELIANCE.NS",
            timeframe = ChartTimeframe.D1,
            values = mapOf(20 to 2500.0, 50 to 2400.0)
        )
        val stock = testStock(symbol = "RELIANCE", name = "Reliance Industries", price = 2500.0)

        val ruleGt = PriceVsMaConditionRule(
            id = "p1",
            timeframe = ChartTimeframe.D1,
            maType = MovingAverageType.EMA,
            period = 20,
            leftOperand = PriceMaOperand.CURRENT_CLOSE,
            rightOperand = PriceMaOperand.CURRENT_MA,
            operator = RuleComparisonOperator.GREATER_THAN,
            comparisonOp = PriceMaComparisonOperator.GT,
            multiplier = 1.0
        )
        assertFalse(ScreenerEvaluator.evaluatePriceVsMaRule(stock, ruleGt))
        assertTrue(ScreenerEvaluator.evaluatePriceVsMaRule(stock, ruleGt.copy(comparisonOp = PriceMaComparisonOperator.GTE)))
        assertFalse(ScreenerEvaluator.evaluatePriceVsMaRule(stock, ruleGt.copy(comparisonOp = PriceMaComparisonOperator.LT)))
        assertTrue(ScreenerEvaluator.evaluatePriceVsMaRule(stock, ruleGt.copy(comparisonOp = PriceMaComparisonOperator.LTE)))

        // Multiplier check: 2500 > 2400 * 1.05 (2520) -> false; 2500 > 2400 * 1.02 (2448) -> true
        val rule50 = ruleGt.copy(period = 50, multiplier = 1.05)
        assertFalse(ScreenerEvaluator.evaluatePriceVsMaRule(stock, rule50))
        assertTrue(ScreenerEvaluator.evaluatePriceVsMaRule(stock, rule50.copy(multiplier = 1.02)))
    }

    @Test
    fun `missing EMA 100 and EMA 200 history returns false cleanly without error`() {
        val candles60 = buildDailyCandles(60)
        assertNull(MultiTimeframeTechnicalCalculator.computeLatestEmaValue(candles60, 100))
        assertNull(MultiTimeframeTechnicalCalculator.computeLatestEmaValue(candles60, 200))
        assertEquals(
            setOf(5, 10, 20, 30, 50),
            MultiTimeframeTechnicalCalculator.computeLatestEmaMap(
                candles60,
                TechnicalScoreHub.EMA_QUICK_PERIODS
            ).keys
        )

        val stock = testStock(
            symbol = "NEWLIST",
            name = "New Listing",
            price = candles60.last().close,
            candlesByTimeframe = mapOf(ChartTimeframe.D1 to candles60)
        )
        val rule200 = PriceVsMaConditionRule(
            id = "p200",
            timeframe = ChartTimeframe.D1,
            maType = MovingAverageType.EMA,
            period = 200,
            comparisonOp = PriceMaComparisonOperator.GT,
            multiplier = 1.0
        )
        assertFalse(ScreenerEvaluator.evaluatePriceVsMaRule(stock, rule200))

        val rule20 = rule200.copy(period = 20)
        assertTrue(ScreenerEvaluator.evaluatePriceVsMaRule(stock, rule20))
    }

    @Test
    fun `explicit preset rule with empty candles and no hub value returns false cleanly`() {
        val stock = testStock(symbol = "EMPTYCO", name = "Empty Candles", price = 100.0)
        val rule = PriceVsMaConditionRule(
            id = "p100",
            timeframe = ChartTimeframe.D1,
            maType = MovingAverageType.EMA,
            period = 100,
            comparisonOp = PriceMaComparisonOperator.GT,
            multiplier = 1.0
        )
        assertFalse(ScreenerEvaluator.evaluatePriceVsMaRule(stock, rule))
    }
}
