package com.example

import com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.StockScores
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.indicator.defaultMasterQualityScreener
import com.example.domain.indicator.pinAndNormalizeMasterScreener
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.IntradayStock
import com.example.domain.model.PriceMaComparisonOperator
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerConditionType
import com.example.domain.model.ScreenerFilterGroup
import com.example.domain.model.StockMetadata
import com.example.domain.model.UnifiedScoreGateRule
import com.example.domain.model.UnifiedScoreMetric
import com.example.domain.model.defaultUnifiedScoreGateRules
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedScoreGateTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @After
    fun tearDown() {
        UnifiedScoreEngine.clearCache()
    }

    private fun sampleStock(symbol: String = "TCS.NS"): IntradayStock = IntradayStock(
        metadata = StockMetadata(
            symbol = symbol,
            ticker = symbol.substringBefore('.'),
            companyName = "Test Co",
            sector = "IT",
            marketCapCategory = com.example.domain.model.MarketCapCategory.LARGE,
            marketCapCr = 50_000L,
            exchange = "NSE",
            fundamentals = com.example.domain.model.FundamentalMetrics(0.0, 0.0, 0.0, 0.0, peRatio = 20.0, roePct = 18.0)
        ),
        lastPrice = 1000.0,
        previousClose = 990.0,
        openPrice = 995.0,
        dayHigh = 1010.0,
        dayLow = 988.0,
        week52High = 1100.0,
        week52Low = 800.0,
        volume = 100_000L,
        weekAvgVolume = 80_000L,
        volumeVsWeekAvgPercent = 25.0,
        downFrom52WHighPercent = -9.1,
        upFrom52WLowPercent = 25.0,
        change = 10.0,
        changePercent = 1.01,
        candles = emptyList(),
        technicals = com.example.domain.model.TechnicalSummary(
            rsi14 = 50.0,
            macdLine = 0.0,
            macdSignal = 0.0,
            macdHistogram = 0.0,
            isMacdBullish = false,
            vwap = 1000.0,
            vwapSeries = emptyList(),
            ema20Series = emptyList(),
            ema50Series = emptyList(),
            volumeRatio = 1.0,
            pivots = com.example.domain.model.PivotLevels(1000.0, 1020.0, 1040.0, 980.0, 960.0),
            primarySignal = com.example.domain.model.IntradaySignal.CONSOLIDATING,
            technicalScore = 50,
            technicalRating = com.example.domain.model.ScoreRating.NEUTRAL
        ),
        fundamentalSummary = com.example.domain.model.FundamentalSummary(
            metrics = com.example.domain.model.FundamentalMetrics(0.0, 0.0, 0.0, 0.0, peRatio = 20.0, roePct = 18.0),
            fundamentalScore = 50,
            fundamentalRating = com.example.domain.model.ScoreRating.NEUTRAL
        ),
        lastUpdatedMillis = 0L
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
        val overridden = base.copy(
            fsScore = fs,
            rsScore = rs,
            ssScore = ss,
            msScore = ms,
            masScore = mas
        )
        return mapOf(overridden.symbol to overridden)
    }

    @Test
    fun masterQualityScreener_includesOptionalDefaultOffUnifiedScoreGateAndPreservesFlags() {
        val master = defaultMasterQualityScreener()
        val normalized = pinAndNormalizeMasterScreener(listOf(master)).last()
        assertEquals(MASTER_QUALITY_SCREENER_ID, normalized.id)
        assertFalse(normalized.canDelete)
        assertFalse(normalized.alertEnabled)

        val gateInstances = normalized.conditionConfig.filterGroups
            .flatMap { it.conditions }
            .filter { it.type == ScreenerConditionType.UNIFIED_SCORE_GATE }
        assertEquals(1, gateInstances.size)
        assertFalse(gateInstances.first().enabled)
        assertEquals(5, gateInstances.first().unifiedScoreGateRules?.size)
        assertEquals(ConditionMatchMode.AT_LEAST_N, gateInstances.first().unifiedScoreGateMatchMode)
        assertEquals(3, gateInstances.first().unifiedScoreGateMinMatchCount)
    }

    @Test
    fun normalizeMasterScreener_appendsUnifiedScoreGateToLegacyPersistedConfig() {
        val master = defaultMasterQualityScreener()
        val withoutGate = master.copy(
            conditionConfig = master.conditionConfig.copy(
                filterGroups = master.conditionConfig.filterGroups.filterNot { g ->
                    g.conditions.any { it.type == ScreenerConditionType.UNIFIED_SCORE_GATE }
                }
            )
        )
        val migrated = pinAndNormalizeMasterScreener(listOf(withoutGate)).last()
        val gateInstances = migrated.conditionConfig.filterGroups
            .flatMap { it.conditions }
            .filter { it.type == ScreenerConditionType.UNIFIED_SCORE_GATE }
        assertEquals(1, gateInstances.size)
        assertFalse(gateInstances.first().enabled)
    }

    @Test
    fun evaluateUnifiedScoreGate_matchesAnyNWithNullHandling() {
        val stock = sampleStock("RELIANCE.NS")
        // FS=80 (pass >60), RS=60 (pass >55), SS=null (skipped/not pass), MS=null (skipped/not pass), MAS=75 (pass >50)
        val map = scoresMapFor(stock, fs = 80, rs = 60, ss = null, ms = null, mas = 75)
        val cfg3 = ScreenerConditionConfig(
            unifiedScoreGateEnabled = true,
            unifiedScoreGateMatchMode = ConditionMatchMode.AT_LEAST_N,
            unifiedScoreGateMinMatchCount = 3,
            unifiedScoreGateRules = defaultUnifiedScoreGateRules()
        )
        assertTrue(ScreenerEvaluator.evaluateUnifiedScoreGate(stock, cfg3, map))

        val cfg4 = cfg3.copy(unifiedScoreGateMinMatchCount = 4)
        assertFalse(ScreenerEvaluator.evaluateUnifiedScoreGate(stock, cfg4, map))

        val cfgAll = cfg3.copy(unifiedScoreGateMatchMode = ConditionMatchMode.ALL)
        assertFalse(ScreenerEvaluator.evaluateUnifiedScoreGate(stock, cfgAll, map))
    }

    @Test
    fun evaluateUnifiedScoreGate_respectsOperatorsAndDisabledRules() {
        val stock = sampleStock("HDFCBANK.NS")
        val map = scoresMapFor(stock, fs = 60, rs = 40, ss = 70, ms = 50, mas = 25)
        val cfg = ScreenerConditionConfig(
            unifiedScoreGateEnabled = true,
            unifiedScoreGateMatchMode = ConditionMatchMode.ALL,
            unifiedScoreGateRules = listOf(
                UnifiedScoreGateRule("r1", UnifiedScoreMetric.FS, PriceMaComparisonOperator.GTE, 60.0, true),
                UnifiedScoreGateRule("r2", UnifiedScoreMetric.RS, PriceMaComparisonOperator.LT, 45.0, true),
                UnifiedScoreGateRule("r3", UnifiedScoreMetric.SS, PriceMaComparisonOperator.GT, 65.0, true),
                UnifiedScoreGateRule("r4", UnifiedScoreMetric.MS, PriceMaComparisonOperator.LTE, 50.0, true),
                UnifiedScoreGateRule("r5", UnifiedScoreMetric.MAS, PriceMaComparisonOperator.GT, 90.0, false)
            )
        )
        assertTrue(ScreenerEvaluator.evaluateUnifiedScoreGate(stock, cfg, map))
    }

    @Test
    fun conditionGroupsJson_roundTripsUnifiedScoreGateStateCleanly() {
        val master = defaultMasterQualityScreener()
        val updatedGroups = master.conditionConfig.filterGroups.map { g ->
            if (g.groupId == "mq_grp_3_unified_scores") {
                g.copy(
                    conditions = g.conditions.map { inst ->
                        inst.copy(
                            enabled = true,
                            unifiedScoreGateMatchMode = ConditionMatchMode.AT_LEAST_N,
                            unifiedScoreGateMinMatchCount = 4,
                            unifiedScoreGateRules = inst.unifiedScoreGateRules?.map { r ->
                                if (r.metric == UnifiedScoreMetric.SS) {
                                    r.copy(operator = PriceMaComparisonOperator.GTE, threshold = 62.5)
                                } else {
                                    r
                                }
                            }
                        )
                    }
                )
            } else {
                g
            }
        }
        val encoded = json.encodeToString(ListSerializer(ScreenerFilterGroup.serializer()), updatedGroups)
        val decoded = json.decodeFromString(ListSerializer(ScreenerFilterGroup.serializer()), encoded)
        val gate = decoded.flatMap { it.conditions }.first { it.type == ScreenerConditionType.UNIFIED_SCORE_GATE }
        assertTrue(gate.enabled)
        assertEquals(4, gate.unifiedScoreGateMinMatchCount)
        val ssRule = gate.unifiedScoreGateRules!!.first { it.metric == UnifiedScoreMetric.SS }
        assertEquals(PriceMaComparisonOperator.GTE, ssRule.operator)
        assertEquals(62.5, ssRule.threshold, 1e-6)
    }
}
