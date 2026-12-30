package com.example

import com.example.domain.indicator.PriceIndicatorCalculator
import com.example.domain.indicator.ScreenerAstEngine
import com.example.domain.model.AstIndicatorCatalog
import com.example.domain.model.AstTimeframe
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CompareOp
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.Operand
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorConditionRule
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorRangeMode
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.ReturnSummary
import com.example.domain.model.ScreenerMetricCatalog
import com.example.domain.model.ScreenerNode
import com.example.domain.model.StockFundamentals
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenerAdvancedIndicatorsTest {

    private fun buildTestStock(symbol: String, candles: List<OhlcCandle>): IntradayStock = IntradayStock(
        metadata = StockMetadata(
            symbol = symbol,
            companyName = "Test Corp",
            exchange = "NSE",
            sector = "IT",
            marketCapCr = 5000L,
            fundamentals = StockFundamentals(peRatio = 20.0, roePct = 18.0)
        ),
        lastPrice = candles.last().close,
        previousClose = candles.getOrNull(candles.lastIndex - 1)?.close ?: candles.last().close,
        openPrice = candles.last().open,
        dayHigh = candles.last().high,
        dayLow = candles.last().low,
        volume = candles.last().volume,
        candles = candles,
        candlesByTimeframe = mapOf(ChartTimeframe.D1 to candles),
        candlesByPriceTimeframe = mapOf(PriceIndicatorTimeframe.D1 to candles),
        technicals = TechnicalSnapshot(),
        fundamentalSummary = FundamentalSummary(),
        returnSummary = ReturnSummary()
    )

    private fun trendingCandles(count: Int, startPrice: Double = 100.0): List<OhlcCandle> {
        val baseTs = 1_700_000_000L
        return List(count) { i ->
            val close = startPrice + i * 1.5
            OhlcCandle(
                timestampSec = baseTs + i * 86_400L,
                open = close - 0.8,
                high = close + 2.0,
                low = close - 2.0,
                close = close,
                volume = 100_000L + i * 1_000L
            )
        }
    }

    @Test
    fun weightedCloseMatchesFormulaAndOffsets() {
        val candle = OhlcCandle(timestampSec = 1_700_000_000L, open = 100.0, high = 120.0, low = 80.0, close = 110.0, volume = 1000L)
        val expected = (120.0 + 80.0 + 2.0 * 110.0) / 4.0 // 105.0
        assertEquals(expected, PriceIndicatorCalculator.computeBarValue(candle, PriceIndicatorSource.WEIGHTED_CLOSE), 1e-9)

        val candles = trendingCandles(30)
        val stock = buildTestStock("TEST_WC", candles)
        val opPrev2 = PriceIndicatorOperand(
            source = PriceIndicatorSource.WEIGHTED_CLOSE,
            timeframe = PriceIndicatorTimeframe.D1,
            candleOffset = 2
        )
        val reading = PriceIndicatorCalculator.computeReading(stock, opPrev2, useIncompleteCandle = true)
        assertNotNull(reading)
        val target = candles[candles.lastIndex - 2]
        assertEquals((target.high + target.low + 2.0 * target.close) / 4.0, reading!!.current, 1e-6)
    }

    @Test
    fun wmaAndVwmaComputeAccurately() {
        val candles = listOf(
            OhlcCandle(1L, 10.0, 10.0, 10.0, 10.0, 100L),
            OhlcCandle(86401L, 20.0, 20.0, 20.0, 20.0, 200L),
            OhlcCandle(172801L, 30.0, 30.0, 30.0, 30.0, 500L)
        )
        val stock = buildTestStock("TEST_MA", candles)
        val wma3 = PriceIndicatorCalculator.computeReading(
            stock,
            PriceIndicatorOperand(source = PriceIndicatorSource.WMA, timeframe = PriceIndicatorTimeframe.D1, period = 3, candleOffset = 0),
            useIncompleteCandle = true
        )
        val expectedWma = (10.0 * 1 + 20.0 * 2 + 30.0 * 3) / 6.0
        assertEquals(expectedWma, wma3!!.current, 1e-6)

        val vwma3 = PriceIndicatorCalculator.computeReading(
            stock,
            PriceIndicatorOperand(source = PriceIndicatorSource.VWMA, timeframe = PriceIndicatorTimeframe.D1, period = 3, candleOffset = 0),
            useIncompleteCandle = true
        )
        val expectedVwma = (10.0 * 100 + 20.0 * 200 + 30.0 * 500) / (100.0 + 200.0 + 500.0)
        assertEquals(expectedVwma, vwma3!!.current, 1e-6)
    }

    @Test
    fun ichimokuChikouAndSpansHaveNoLookAheadBias() {
        val candles = trendingCandles(100)
        val stock = buildTestStock("TEST_ICHI", candles)
        val chikou = PriceIndicatorCalculator.computeReading(
            stock,
            PriceIndicatorOperand(source = PriceIndicatorSource.ICHIMOKU_CHIKOU, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            useIncompleteCandle = true
        )
        assertEquals(candles[candles.lastIndex - 26].close, chikou!!.current, 1e-6)

        val senkouA = PriceIndicatorCalculator.computeReading(
            stock,
            PriceIndicatorOperand(source = PriceIndicatorSource.ICHIMOKU_SENKOU_A, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            useIncompleteCandle = true
        )
        val senkouB = PriceIndicatorCalculator.computeReading(
            stock,
            PriceIndicatorOperand(source = PriceIndicatorSource.ICHIMOKU_SENKOU_B, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            useIncompleteCandle = true
        )
        assertNotNull(senkouA)
        assertNotNull(senkouB)
        assertTrue(senkouA!!.current > senkouB!!.current)

        val shortStock = buildTestStock("TEST_ICHI_SHORT", trendingCandles(20))
        assertNull(
            PriceIndicatorCalculator.computeReading(
                shortStock,
                PriceIndicatorOperand(source = PriceIndicatorSource.ICHIMOKU_CHIKOU, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
                useIncompleteCandle = true
            )
        )
    }

    @Test
    fun rollingHighestAndLowestWorkOnDerivedPricesInBothEngines() {
        val candles = trendingCandles(40)
        val stock = buildTestStock("TEST_ROLL", candles)
        val maxOhlc4Rule = PriceIndicatorConditionRule(
            id = "roll_1",
            left = PriceIndicatorOperand(source = PriceIndicatorSource.CLOSE, timeframe = PriceIndicatorTimeframe.D1, candleOffset = 0),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(
                source = PriceIndicatorSource.OHLC4,
                timeframe = PriceIndicatorTimeframe.D1,
                candleOffset = 1,
                rangeMode = PriceIndicatorRangeMode.MAX_N,
                rangeLength = 20
            )
        )
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, maxOhlc4Rule, defaultUseIncomplete = true))

        val astRule = ScreenerNode.Rule(
            id = "ast_roll_1",
            left = Operand.Indicator(timeframe = AstTimeframe.DAILY, offset = 0, key = "close"),
            operator = CompareOp.GT,
            right = Operand.Indicator(
                timeframe = AstTimeframe.DAILY,
                offset = 1,
                key = "high",
                rangeMode = PriceIndicatorRangeMode.MAX_N,
                rangeLength = 20
            )
        )
        assertEquals(true, ScreenerAstEngine.evaluate(astRule, stock, liveCandleMode = true))
    }

    @Test
    fun newIndicatorsEvaluateAndSearchAliasesMatchWithoutDuplicates() {
        val candles = trendingCandles(100)
        val stock = buildTestStock("TEST_IND", candles)
        val sourcesToCheck = listOf(
            PriceIndicatorSource.SUPERTREND_DIR,
            PriceIndicatorSource.MACD_SIGNAL,
            PriceIndicatorSource.MACD_HIST,
            PriceIndicatorSource.BB_WIDTH,
            PriceIndicatorSource.ATR,
            PriceIndicatorSource.ADX,
            PriceIndicatorSource.PLUS_DI,
            PriceIndicatorSource.MINUS_DI,
            PriceIndicatorSource.CCI,
            PriceIndicatorSource.STOCH_K,
            PriceIndicatorSource.STOCH_D,
            PriceIndicatorSource.WILLIAMS_R,
            PriceIndicatorSource.OBV,
            PriceIndicatorSource.MFI,
            PriceIndicatorSource.ROC
        )
        sourcesToCheck.forEach { src ->
            val r = PriceIndicatorCalculator.computeReading(
                stock,
                PriceIndicatorOperand(source = src, timeframe = PriceIndicatorTimeframe.D1, period = 1, candleOffset = 0),
                useIncompleteCandle = true
            )
            assertNotNull("Expected reading for $src", r)
            assertTrue("Expected finite value for $src", r!!.current.isFinite())
        }

        // Backward compatibility: legacy RSI with period=1 resolves to RSI(14)
        assertEquals(14, PriceIndicatorSource.RSI.effectivePeriod(1))
        assertEquals(
            ScreenerMetricCatalog.canonicalMetrics.size,
            ScreenerMetricCatalog.canonicalMetrics.distinctBy { it.key }.size
        )
        assertEquals(
            AstIndicatorCatalog.items.size,
            AstIndicatorCatalog.items.distinctBy { it.key }.size
        )

        // Alias search tests
        assertTrue(ScreenerMetricCatalog.matchesQuery(ScreenerMetricCatalog.findByKey("hlc3")!!, "typical price"))
        assertTrue(ScreenerMetricCatalog.matchesQuery(ScreenerMetricCatalog.findByKey("weighted_close")!!, "hlcc4"))
        assertTrue(ScreenerMetricCatalog.matchesQuery(ScreenerMetricCatalog.findByKey("upper_bb")!!, "bb upper"))
        assertTrue(ScreenerMetricCatalog.matchesQuery(ScreenerMetricCatalog.findByKey("ichimoku_senkou_a")!!, "span a"))
        assertFalse(ScreenerMetricCatalog.matchesQuery(ScreenerMetricCatalog.findByKey("rsi_14")!!, "bollinger"))
        assertTrue(AstIndicatorCatalog.matchesQuery(AstIndicatorCatalog.metaForKey("vwma")!!, "vol ma"))
        assertTrue(AstIndicatorCatalog.matchesQuery(AstIndicatorCatalog.metaForKey("williams_r")!!, "w%r"))
    }
}
