package com.example

import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.StockScores
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.IntradayStock
import com.example.domain.model.PriceMaComparisonOperator
import com.example.domain.model.ScreenerConditionInstance
import com.example.domain.model.ScreenerConditionType
import com.example.domain.model.ScreenerFilterGroup
import com.example.domain.model.StockMetadata
import com.example.domain.model.UnifiedScoreMetric
import com.example.domain.model.inlineUnifiedScoreMetric
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineSectionScoreAndTotalTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @After
    fun tearDown() {
        UnifiedScoreEngine.clearCache()
    }

    private fun sampleStock(symbol: String = "INFY.NS"): IntradayStock = IntradayStock(
        metadata = StockMetadata(
            symbol = symbol,
            ticker = symbol.substringBefore('.'),
            companyName = "Test Co",
            exchange = "NSE"
        ),
        lastPrice = 1500.0,
        previousClose = 1480.0,
        openPrice = 1490.0,
        dayHigh = 1515.0,
        dayLow = 1485.0,
        week52High = 1650.0,
        week52Low = 1200.0,
        volume = 120_000L,
        weekAvgVolume = 90_000L,
        volumeVsWeekAvgPercent = 33.3,
        downFrom52WHighPercent = -9.1,
        upFrom52WLowPercent = 25.0,
        change = 20.0,
        changePercent = 1.35,
        candles = emptyList()
    )

    private fun scoresMapFor(
        stock: IntradayStock,
        fs: Int,
        rs: Int?,
        ss: Int?,
        ms: Int?,
        mas: Int?
    ): Map<String, StockScores> {
        val base = UnifiedScoreEngine.compute(stock, publishToCache = false)
        val total = UnifiedScoreEngine.computeTotalScore(fs, rs, ss, ms, mas)
        val overridden = base.copy(
            fsScore = fs,
            rsScore = rs,
            ssScore = ss,
            msScore = ms,
            masScore = mas,
            totalScore = total
        )
        return mapOf(overridden.symbol to overridden)
    }

    @Test
    fun computeTotalScore_averagesOnlyNonNullScoresAndClamps() {
        assertNull(UnifiedScoreEngine.computeTotalScore(null, null, null, null, null))
        assertEquals(70, UnifiedScoreEngine.computeTotalScore(60, 80, null, null, null))
        assertEquals(67, UnifiedScoreEngine.computeTotalScore(50, 70, 80, null, null))
        assertEquals(100, UnifiedScoreEngine.computeTotalScore(120, 100, null, null, null))
        assertEquals(0, UnifiedScoreEngine.computeTotalScore(-15, 0, null, null, null))
        assertEquals(60, UnifiedScoreEngine.computeTotalScore(40, 50, 60, 70, 80))
    }

    @Test
    fun inlineUnifiedScoreMetric_mapsExpectedSections() {
        assertEquals(UnifiedScoreMetric.FS, ScreenerConditionType.FUNDAMENTAL_SCORE.inlineUnifiedScoreMetric())
        assertEquals(UnifiedScoreMetric.MAS, ScreenerConditionType.PRICE_VS_MA.inlineUnifiedScoreMetric())
        assertEquals(UnifiedScoreMetric.SS, ScreenerConditionType.SHAREHOLDING_QOQ.inlineUnifiedScoreMetric())
        assertEquals(UnifiedScoreMetric.RS, ScreenerConditionType.RETURN_PERIODS.inlineUnifiedScoreMetric())
        assertEquals(UnifiedScoreMetric.MS, ScreenerConditionType.MARGIN_SCORE.inlineUnifiedScoreMetric())
        assertNull(ScreenerConditionType.VOLUME.inlineUnifiedScoreMetric())
    }

    @Test
    fun evaluateInlineScoreThreshold_supportsOperatorsAndSkipsMissingScoresAsFalse() {
        val stock = sampleStock()
        val map = scoresMapFor(stock, fs = 75, rs = 60, ss = null, ms = 40, mas = 80)

        assertTrue(ScreenerEvaluator.evaluateInlineScoreThreshold(stock, UnifiedScoreMetric.FS, PriceMaComparisonOperator.GTE, 75.0, map))
        assertFalse(ScreenerEvaluator.evaluateInlineScoreThreshold(stock, UnifiedScoreMetric.FS, PriceMaComparisonOperator.GT, 75.0, map))
        assertTrue(ScreenerEvaluator.evaluateInlineScoreThreshold(stock, UnifiedScoreMetric.MS, PriceMaComparisonOperator.LT, 50.0, map))
        assertTrue(ScreenerEvaluator.evaluateInlineScoreThreshold(stock, UnifiedScoreMetric.MS, PriceMaComparisonOperator.LTE, 40.0, map))
        assertFalse(ScreenerEvaluator.evaluateInlineScoreThreshold(stock, UnifiedScoreMetric.SS, PriceMaComparisonOperator.GTE, 0.0, map))
    }

    @Test
    fun inlineScoreFields_roundTripThroughConditionGroupsJson() {
        val instance = ScreenerConditionInstance(
            id = "sec_fs",
            type = ScreenerConditionType.FUNDAMENTAL_SCORE,
            enabled = true,
            inlineScoreEnabled = true,
            inlineScoreOperator = PriceMaComparisonOperator.GTE,
            inlineScoreThreshold = 70.0
        )
        val group = ScreenerFilterGroup(
            id = "grp_1",
            conditions = listOf(instance)
        )
        val encoded = json.encodeToString(ListSerializer(ScreenerFilterGroup.serializer()), listOf(group))
        val decoded = json.decodeFromString(ListSerializer(ScreenerFilterGroup.serializer()), encoded)
        val restored = decoded.single().conditions.single()

        assertTrue(restored.inlineScoreEnabled)
        assertEquals(PriceMaComparisonOperator.GTE, restored.inlineScoreOperator)
        assertEquals(70.0, restored.inlineScoreThreshold, 1e-6)
    }

    @Test
    fun compute_populatesTotalScoreOnStockScores() {
        val stock = sampleStock()
        val computed = UnifiedScoreEngine.compute(stock, publishToCache = false)
        val expected = UnifiedScoreEngine.computeTotalScore(
            fsScore = computed.fsScore,
            rsScore = computed.rsScore,
            ssScore = computed.ssScore,
            msScore = computed.msScore,
            masScore = computed.masScore
        )
        assertEquals(expected, computed.totalScore)
    }
}
