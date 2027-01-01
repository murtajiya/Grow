package com.example

import com.example.data.backup.AppBackupManager
import com.example.data.backup.AppBackupPayload
import com.example.data.backup.AppBackupSettings
import com.example.data.repository.MasterVolumeGainerHub
import com.example.domain.indicator.MvgTimeframe
import com.example.domain.indicator.PriceIndicatorCalculator
import com.example.domain.indicator.ScreenerAstEngine
import com.example.domain.model.AstIndicatorCatalog
import com.example.domain.model.AstTimeframe
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CompareOp
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.ScoreRating
import com.example.domain.model.Operand
import com.example.domain.model.ScreenerNode
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import com.example.notifications.PortfolioAlertEngine
import com.example.ui.components.ChartViewSortOption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FiveUpdatesVerificationTest {

    private val baseNowSec = 1798020000L
    private val baseNowMillis = baseNowSec * 1000L
    private val daySec = 86_400L

    @Before
    fun setup() {
        MasterVolumeGainerHub.clearForTesting()
    }

    @After
    fun tearDown() {
        MasterVolumeGainerHub.clearForTesting()
    }

    private fun buildTestStock(symbol: String, dailyCandles: List<OhlcCandle>): IntradayStock {
        val last = dailyCandles.last()
        val prevClose = dailyCandles.getOrNull(dailyCandles.lastIndex - 1)?.close ?: last.close
        val metrics = FundamentalMetrics(0.0, 0.0, 0.0, 0.0, peRatio = 18.0, roePct = 20.0)
        return IntradayStock(
            metadata = StockMetadata(
                symbol = symbol,
                ticker = symbol.substringBefore('.'),
                companyName = "Alpha Corp",
                exchange = "NSE",
                sector = "IT",
                marketCapCategory = MarketCapCategory.LARGE,
                marketCapCr = 50000L,
                fundamentals = metrics
            ),
            lastPrice = last.close,
            previousClose = prevClose,
            openPrice = last.open,
            dayHigh = last.high,
            dayLow = last.low,
            week52High = last.high,
            week52Low = last.low,
            volume = last.volume,
            weekAvgVolume = last.volume,
            volumeVsWeekAvgPercent = 0.0,
            downFrom52WHighPercent = 0.0,
            upFrom52WLowPercent = 0.0,
            change = last.close - prevClose,
            changePercent = if (prevClose > 0.0) ((last.close - prevClose) / prevClose) * 100.0 else 0.0,
            candles = dailyCandles,
            candlesByTimeframe = mapOf(ChartTimeframe.D1 to dailyCandles),
            candlesByPriceTimeframe = mapOf(PriceIndicatorTimeframe.D1 to dailyCandles),
            technicals = TechnicalSummary(
                rsi14 = 62.0,
                macdLine = 1.0,
                macdSignal = 0.5,
                macdHistogram = 0.5,
                isMacdBullish = true,
                vwap = last.close * 0.99,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 2.0,
                pivots = PivotLevels(last.close, last.close, last.close, last.close, last.close),
                primarySignal = IntradaySignal.CONSOLIDATING,
                technicalScore = 70,
                technicalRating = ScoreRating.BUY
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = metrics,
                fundamentalScore = 70,
                fundamentalRating = ScoreRating.BUY
            ),
            lastUpdatedMillis = baseNowMillis
        )
    }

    private fun buildRisingVolumeCandles(count: Int = 25): List<OhlcCandle> =
        List(count) { idx ->
            val ts = baseNowSec - (count - idx).toLong() * daySec
            val base = 100.0 + idx * 0.5
            val isSurge = idx >= count - 4
            val close = if (isSurge) base + 3.0 else base + (if (idx % 2 == 0) 0.2 else -0.1)
            val vol = if (isSurge) 500_000L else 100_000L
            OhlcCandle(
                timestampSec = ts,
                open = base,
                high = close + 0.5,
                low = base - 0.5,
                close = close,
                volume = vol
            )
        }

    @Test
    fun compareOperators_useCompactMathSymbols() {
        assertEquals(">", CompareOp.GT.label)
        assertEquals("<", CompareOp.LT.label)
        assertEquals("≥", CompareOp.GTE.label)
        assertEquals("≤", CompareOp.LTE.label)
        assertEquals("=", CompareOp.EQ.label)
        assertEquals("≠", CompareOp.NEQ.label)

        assertEquals(">", PriceComparisonOperator.GREATER_THAN.label)
        assertEquals("<", PriceComparisonOperator.LESS_THAN.label)
        assertEquals("≥", PriceComparisonOperator.GREATER_THAN_OR_EQUAL.label)
        assertEquals("≤", PriceComparisonOperator.LESS_THAN_OR_EQUAL.label)
        assertEquals("=", PriceComparisonOperator.EQUAL_TO.label)
    }

    @Test
    fun astIndicatorCatalog_exposesMvgAttributes() {
        val keys = AstIndicatorCatalog.items.map { it.key }.toSet()
        assertTrue(keys.contains("mvg"))
        assertTrue(keys.contains("mvg_bullish"))
        assertTrue(keys.contains("mvg_bearish"))
        assertTrue(keys.contains("mvg_pressure"))
        assertTrue(keys.contains("mvg_confidence"))
    }

    @Test
    fun mvgHub_updateFromStocks_matchesScreenerAstAndCalculator() {
        val candles = buildRisingVolumeCandles(25)
        val stock = buildTestStock("INFY.NS", candles)

        MasterVolumeGainerHub.updateFromStocks(listOf(stock))
        MasterVolumeGainerHub.setGlobalTimeframe(MvgTimeframe.D1)

        val hubScore = MasterVolumeGainerHub.resolve("INFY.NS", MvgTimeframe.D1)?.score
        assertNotNull("Expected real MVG score from cached D1 candles", hubScore)

        val calcReading = PriceIndicatorCalculator.computeReading(
            stock = stock,
            operand = PriceIndicatorOperand(
                source = PriceIndicatorSource.MVG_SCORE,
                timeframe = PriceIndicatorTimeframe.D1
            ),
            useIncompleteCandle = true,
            referenceTimeSec = baseNowSec
        )
        assertEquals(hubScore!!.toDouble(), calcReading!!.current!!, 0.001)

        val rule = ScreenerNode.Rule(
            id = "mvg_rule_1",
            left = Operand.Indicator(
                timeframe = AstTimeframe.LATEST,
                key = "mvg"
            ),
            operator = CompareOp.GTE,
            right = Operand.Constant(hubScore.toDouble())
        )
        assertEquals(true, ScreenerAstEngine.evaluate(rule, stock, liveCandleMode = true))

        val tooHighRule = rule.copy(right = Operand.Constant((hubScore + 1).toDouble()))
        assertEquals(false, ScreenerAstEngine.evaluate(tooHighRule, stock, liveCandleMode = true))
    }

    @Test
    fun backupManager_roundTrip_validation_and_merge() {
        val original = AppBackupPayload(
            exportedAtMillis = 1798020000000L,
            appVersionCode = 74,
            appVersionName = "1.2.50",
            portfolioHoldings = listOf(PortfolioHolding("TCS.NS", quantity = 10.0, avgBuyPrice = 3800.0)),
            watchlistSymbols = listOf("RELIANCE.NS", "HDFCBANK.NS"),
            tableAndUiPrefsSnapshot = mapOf("table_column_order_portfolio" to "s:[\"D%\",\"MVG\"]"),
            settings = AppBackupSettings(
                isDarkTheme = true,
                themeModeKey = "AMOLED",
                dataSaverEnabled = false
            )
        )

        val json = AppBackupManager.encodeToJson(original)
        val parsed = AppBackupManager.parseAndValidate(json).getOrThrow()
        assertEquals(original.formatId, parsed.formatId)
        assertEquals(original.portfolioHoldings, parsed.portfolioHoldings)
        assertEquals(original.watchlistSymbols, parsed.watchlistSymbols)
        assertEquals(original.tableAndUiPrefsSnapshot, parsed.tableAndUiPrefsSnapshot)
        assertEquals("AMOLED", parsed.settings.themeModeKey)

        // Reject malformed or wrong-format payloads cleanly
        assertTrue(AppBackupManager.parseAndValidate("").isFailure)
        assertTrue(AppBackupManager.parseAndValidate("not json").isFailure)
        assertTrue(AppBackupManager.parseAndValidate("{\"formatId\":\"wrong\"}").isFailure)
        assertTrue(
            AppBackupManager.parseAndValidate(
                "{\"formatId\":\"stockpulse_grow_backup\",\"schemaVersion\":99}"
            ).isFailure
        )

        // Merge combines portfolio/watchlist/uiPrefs cleanly without losing existing entries
        val incoming = AppBackupPayload(
            portfolioHoldings = listOf(PortfolioHolding("INFY.NS", quantity = 5.0, avgBuyPrice = 1500.0)),
            watchlistSymbols = listOf("TCS.NS", "RELIANCE.NS"),
            tableAndUiPrefsSnapshot = mapOf("theme_mode" to "s:LIGHT")
        )
        val merged = AppBackupManager.mergePayloads(original, incoming)
        assertEquals(setOf("TCS.NS", "INFY.NS"), merged.portfolioHoldings.map { it.symbol }.toSet())
        assertEquals(setOf("RELIANCE.NS", "HDFCBANK.NS", "TCS.NS"), merged.watchlistSymbols.toSet())
        assertEquals(2, merged.tableAndUiPrefsSnapshot.size)
    }

    @Test
    fun portfolioAlertNormalization_and_chartSortOptions() {
        assertEquals("RELIANCE", MasterVolumeGainerHub.normalizeSymbol("NSE:RELIANCE.NS"))
        assertEquals("RELIANCE", MasterVolumeGainerHub.normalizeSymbol("RELIANCE-EQ"))
        assertEquals("RELIANCE", MasterVolumeGainerHub.normalizeSymbol("reliance.bo"))

        val sortNames = ChartViewSortOption.entries.map { it.shortLabel }.toSet()
        assertTrue("A–Z" in sortNames)
        assertTrue("Z–A" in sortNames)
        assertTrue("MVG ↓" in sortNames)
    }
}
