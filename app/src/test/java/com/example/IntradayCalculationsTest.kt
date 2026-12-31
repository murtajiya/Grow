package com.example

import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.remote.ScannerColumns
import com.example.data.remote.TradingViewScanRow
import com.example.data.remote.NetworkModule
import com.example.data.repository.MarketRepository
import com.example.data.repository.MarketUniverse
import com.example.domain.indicator.BrokerageCalculator
import com.example.domain.indicator.FundamentalScorer
import com.example.domain.indicator.MovingAverageBitmask
import com.example.domain.indicator.PriceIndicatorCalculator
import com.example.domain.indicator.ScreenerCriteria
import com.example.domain.indicator.ScreenerEvaluator
import com.example.domain.indicator.TechnicalIndicators
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import com.example.domain.indicator.defaultCriteriaForTab
import com.example.domain.indicator.toCriteria
import com.example.domain.model.ChangePercentFilter
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MaCrossConditionRule
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.MovingAverageCrossPair
import com.example.domain.model.MovingAveragePeriod
import com.example.domain.model.MovingAverageType
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorConditionRule
import com.example.domain.model.PriceIndicatorLookback
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerPreset
import com.example.domain.model.SortOption
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalScoreConditionRule
import com.example.domain.model.TechnicalSummary
import com.example.domain.model.VolumeComparisonMetric
import com.example.domain.model.VolumeConditionRule
import com.example.domain.model.VolumeWeekAvgFilter
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntradayCalculationsTest {

    @Test
    fun `technical indicators compute realistic RSI VWAP Pivots and Strong Buy TS`() {
        val candles = (1..30).map { i ->
            val base = 1000.0 + i * 2.5
            OhlcCandle(
                timestampSec = 1700000000L + i * 300L,
                open = base - 1.0,
                high = base + 3.0,
                low = base - 2.0,
                close = base + 1.5,
                volume = 50_000L + i * 2_000L
            )
        }

        val summary = TechnicalIndicators.compute(
            candles = candles,
            lastPrice = 1076.5,
            dayHigh = 1078.0,
            dayLow = 1000.0,
            previousClose = 1001.0,
            volumeVsWeekAvgPercent = 65.0
        )

        assertTrue("Bullish sequence should yield RSI > 60", summary.rsi14 > 60.0)
        assertTrue("VWAP should be between dayLow and dayHigh", summary.vwap in 1000.0..1078.0)
        assertTrue("MACD should be bullish on uptrend", summary.isMacdBullish)
        assertEquals(candles.size, summary.vwapSeries.size)
        assertEquals(candles.size, summary.ema20Series.size)
        assertEquals(candles.size, summary.ema50Series.size)
        assertTrue("Strong uptrend with volume should score Buy or Strong Buy", summary.technicalScore >= 60)
        assertTrue(
            summary.technicalRating == ScoreRating.STRONG_BUY ||
                summary.technicalRating == ScoreRating.BUY
        )
        assertTrue(summary.pivots.r1 > summary.pivots.pivot)
        assertTrue(summary.pivots.s1 < summary.pivots.pivot)
    }

    @Test
    fun `vwap resets cleanly on IST trading day boundaries`() {
        // Day 1 (10:00 IST) at ~500, Day 2 (10:00 IST) at ~1000
        val day1Sec = 1700022600L // 2023-11-15 04:30 UTC -> 10:00 IST
        val day2Sec = day1Sec + 86400L
        val candles = listOf(
            OhlcCandle(day1Sec, open = 500.0, high = 500.0, low = 500.0, close = 500.0, volume = 1_000_000L),
            OhlcCandle(day2Sec, open = 1000.0, high = 1000.0, low = 1000.0, close = 1000.0, volume = 100_000L)
        )

        val vwapSeries = TechnicalIndicators.computeVwapSeries(candles)
        assertEquals(500.0, vwapSeries[0], 0.01)
        assertEquals(1000.0, vwapSeries[1], 0.01)
    }

    @Test
    fun `fundamental scorer evaluates QoQ QYoY TTM and YoY into SB and Sell ratings`() {
        val strong = FundamentalScorer.evaluate(
            FundamentalMetrics(
                qoqGrowthPct = 12.0,
                qoqYoyGrowthPct = 28.0,
                ttmGrowthPct = 25.0,
                yoyGrowthPct = 22.0,
                peRatio = 24.0,
                roePct = 26.0
            )
        )
        assertTrue(strong.fundamentalScore >= 75)
        assertEquals(ScoreRating.STRONG_BUY, strong.fundamentalRating)

        val weak = FundamentalScorer.evaluate(
            FundamentalMetrics(
                qoqGrowthPct = -8.0,
                qoqYoyGrowthPct = -10.0,
                ttmGrowthPct = -4.0,
                yoyGrowthPct = -6.0,
                peRatio = 85.0,
                roePct = 5.0
            )
        )
        assertTrue(weak.fundamentalScore <= 40)
        assertTrue(weak.fundamentalRating == ScoreRating.SELL || weak.fundamentalRating == ScoreRating.STRONG_SELL)
    }

    @Test
    fun `screener evaluator supports multiple attributes per condition with MCap greater than 1000 Cr and AND vs OR`() {
        val smallSub1000 = sampleStock("SUB1K", marketCapCr = 800L, changePct = 3.5, volWeekPct = 80.0, sector = "IT")
        val itGainer = sampleStock("ITGAIN", marketCapCr = 5000L, changePct = 2.8, volWeekPct = -10.0, sector = "IT")
        val bankDrop = sampleStock("BKDROP", marketCapCr = 5000L, changePct = -2.6, volWeekPct = 75.0, sector = "Banking")
        val pharmaFlat = sampleStock("PHFLAT", marketCapCr = 5000L, changePct = 0.2, volWeekPct = 90.0, sector = "Pharma")
        val universe = listOf(smallSub1000, itGainer, bankDrop, pharmaFlat)

        // Multiple attributes inside % Change (> +2% OR < -2%) AND multiple sectors (IT OR Banking)
        val multiAttrAnd = ScreenerEvaluator.filterAndSort(
            universe,
            ScreenerCriteria(
                conditionLogic = ConditionLogic.AND,
                marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
                selectedChanges = setOf(ChangePercentFilter.UP_2_PLUS, ChangePercentFilter.DOWN_2_PLUS),
                selectedSectors = setOf("IT", "Banking")
            )
        )
        assertEquals(setOf("ITGAIN", "BKDROP"), multiAttrAnd.map { it.metadata.ticker }.toSet())

        // OR across conditions: (% Chg > +2% OR Vol 1W% > +50%)
        val orAcross = ScreenerEvaluator.filterAndSort(
            universe,
            ScreenerCriteria(
                conditionLogic = ConditionLogic.OR,
                marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
                selectedChanges = setOf(ChangePercentFilter.UP_2_PLUS),
                selectedVolWeekAvgs = setOf(VolumeWeekAvgFilter.SURGE_50)
            )
        )
        assertEquals(setOf("ITGAIN", "BKDROP", "PHFLAT"), orAcross.map { it.metadata.ticker }.toSet())
    }

    @Test
    fun `screener evaluator supports Most Bought, MTF Most Traded, and Volume Shockers tabs`() {
        val boughtTop = sampleStock(
            "TATAMOTORS", marketCapCr = 300000L, changePct = 1.8, volWeekPct = 10.0,
            isMostBought = true, mostBoughtRank = 1, mtfLeverage = 5, volume = 500_000L, lastPrice = 900.0
        )
        val boughtSecond = sampleStock(
            "SUZLON", marketCapCr = 75000L, changePct = 3.2, volWeekPct = 65.0,
            isMostBought = true, mostBoughtRank = 2, mtfLeverage = null, volume = 2_000_000L, lastPrice = 60.0
        )
        val mtfHeavy = sampleStock(
            "RELIANCE", marketCapCr = 1700000L, changePct = 0.8, volWeekPct = 40.0,
            isMostBought = false, mostBoughtRank = Int.MAX_VALUE, mtfLeverage = 5, volume = 1_000_000L, lastPrice = 1400.0
        )
        val lowVolStock = sampleStock(
            "HDFCBANK", marketCapCr = 1200000L, changePct = -0.3, volWeekPct = -15.0,
            isMostBought = false, mostBoughtRank = Int.MAX_VALUE, mtfLeverage = 5, volume = 200_000L, lastPrice = 1600.0
        )
        val universe = listOf(boughtSecond, mtfHeavy, boughtTop, lowVolStock)

        val mostBought = ScreenerEvaluator.filterAndSort(
            universe,
            defaultCriteriaForTab(GrowwScreenerTab.MOST_BOUGHT)
        )
        assertEquals(listOf("TATAMOTORS", "SUZLON"), mostBought.map { it.metadata.ticker })

        val mtfTraded = ScreenerEvaluator.filterAndSort(
            universe,
            defaultCriteriaForTab(GrowwScreenerTab.MTF_MOST_TRADED)
        )
        assertEquals(listOf("RELIANCE", "TATAMOTORS", "HDFCBANK"), mtfTraded.map { it.metadata.ticker })

        val shockers = ScreenerEvaluator.filterAndSort(
            universe,
            defaultCriteriaForTab(GrowwScreenerTab.VOLUME_SHOCKERS)
        )
        assertEquals(listOf("SUZLON", "RELIANCE", "TATAMOTORS"), shockers.map { it.metadata.ticker })
    }

    @Test
    fun `market universe covers broad liquid NSE coverage for all screener tabs`() {
        assertTrue("Expected >= 60 stocks in universe", MarketUniverse.stocks.size >= 60)
        assertTrue("Expected >= 25 Most Bought stocks", MarketUniverse.stocks.count { it.isGrowwMostBought } >= 25)
        assertTrue("Expected >= 40 MTF stocks", MarketUniverse.stocks.count { it.mtfLeverage != null } >= 40)
    }

    @Test
    fun `saved screener serializes and converts back to ScreenerCriteria cleanly`() {
        val original = ScreenerCriteria(
            screenerTab = GrowwScreenerTab.MTF_MOST_TRADED,
            timeframe = ChartTimeframe.M15,
            conditionLogic = ConditionLogic.OR,
            marketCapMin = MarketCapMinFilter.ABOVE_25000_CR,
            selectedPresets = setOf(ScreenerPreset.BREAKOUTS),
            selectedChanges = setOf(ChangePercentFilter.UP_2_PLUS, ChangePercentFilter.POSITIVE),
            selectedTsRatings = setOf(ScoreRating.STRONG_BUY, ScoreRating.BUY),
            sortOption = SortOption.TRADED_VALUE_DESC
        )

        val saved = original.toSavedScreener(
            id = "scr_123",
            name = "MTF Breakouts 15m",
            createdAtMillis = 123456L
        )
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val encoded = json.encodeToString(listOf(saved))
        val decoded = json.decodeFromString<List<SavedScreener>>(encoded).single()
        val restored = decoded.toCriteria()

        assertEquals("MTF Breakouts 15m", decoded.name)
        assertEquals(original, restored)
    }

    @Test
    fun `intraday brokerage calculator applies 5x leverage and statutory NSE charges`() {
        val result = BrokerageCalculator.calculate(
            quantity = 100,
            buyPrice = 1000.0,
            sellPrice = 1020.0,
            stopLossPrice = 990.0,
            isIntraday = true,
            isShortSell = false
        )

        assertEquals(202000.0, result.turnover, 0.01)
        assertEquals(20000.0, result.requiredMargin, 0.01)
        assertEquals(2000.0, result.grossPnl, 0.01)
        assertTrue("Net P&L must subtract charges", result.netPnl < result.grossPnl)
        assertTrue("Breakeven must exceed entry price for long", result.breakevenPrice > 1000.0)
        assertEquals(2.0, result.riskRewardRatio, 0.01)
    }

    @Test
    fun `edit screener conditionConfig evaluates per-condition timeframes, AND OR chains, volume history, TS, FS tiers, and 52W extremes`() {
        val base = sampleStock("RELIANCE", marketCapCr = 50_000L, changePct = 2.0, volWeekPct = 80.0, volume = 180_000L, lastPrice = 90.0)
            .copy(
                week52High = 100.0, // 10% down (> 5%)
                week52Low = 70.0,   // ~28.5% up (> 15%)
                oneDayAgoVolume = 200_000L,      // 180k !> 2x(200k)=400k
                dailyWeekAvgVolume = 150_000L,   // 180k !> 1.5x(150k)=225k
                fifteenDayAvgVolume = 100_000L,  // 180k > 1.5x(100k)=150k (SATISFIED!)
                oneMonthAvgVolume = 160_000L     // 180k !> 1.5x(160k)=240k
            )

        val m15Ts52 = base.technicals.copy(technicalScore = 52, technicalRating = ScoreRating.NEUTRAL)
        val d1Ts38 = base.technicals.copy(technicalScore = 38, technicalRating = ScoreRating.SELL)
        val d1Ts74 = base.technicals.copy(technicalScore = 74, technicalRating = ScoreRating.BUY)

        val stockPassesM15 = base.copy(
            technicalsByTimeframe = mapOf(
                ChartTimeframe.M15 to m15Ts52,
                ChartTimeframe.D1 to d1Ts38
            )
        )
        val stockPassesDaily = base.copy(
            technicalsByTimeframe = mapOf(
                ChartTimeframe.M15 to d1Ts38,
                ChartTimeframe.D1 to d1Ts74
            )
        )
        val stockFailsBothTs = base.copy(
            technicalsByTimeframe = mapOf(
                ChartTimeframe.M15 to d1Ts38,
                ChartTimeframe.D1 to d1Ts38
            )
        )

        // Example from spec: 15-minute TS >= 50 OR Daily TS >= 70, plus Vol (OHLCV SMA rule), FS tiers, 52W High > 5%, 52W Low > 15%
        val dailyOhlcForVol = (0 until 25).map { idx ->
            val p = base.lastPrice
            OhlcCandle(
                timestampSec = 1_700_000_000L + idx * 86_400L,
                open = p,
                high = p + 2.0,
                low = p - 2.0,
                close = p,
                volume = if (idx == 24) 250_000L else 100_000L
            )
        }
        val stockPassesM15WithVol = stockPassesM15.copy(candlesByTimeframe = mapOf(ChartTimeframe.D1 to dailyOhlcForVol))
        val stockPassesDailyWithVol = stockPassesDaily.copy(candlesByTimeframe = mapOf(ChartTimeframe.D1 to dailyOhlcForVol))
        val stockFailsBothTsWithVol = stockFailsBothTs.copy(candlesByTimeframe = mapOf(ChartTimeframe.D1 to dailyOhlcForVol))

        val cfg = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = true,
            volumeEnabled = true,
            volumeRules = listOf(
                VolumeConditionRule(
                    id = "vol_1",
                    candlesAgo = 1,
                    smaPeriod = 20,
                    multiplier = 2.0,
                    timeframe = ChartTimeframe.D1,
                    joinOperator = ConditionLogic.AND,
                    enabled = true
                )
            ),
            technicalScoreEnabled = true,
            technicalScoreRules = listOf(
                TechnicalScoreConditionRule(
                    id = "r1",
                    timeframe = ChartTimeframe.M15,
                    minScore = 50,
                    joinOperator = ConditionLogic.AND
                ),
                TechnicalScoreConditionRule(
                    id = "r2",
                    timeframe = ChartTimeframe.D1,
                    minScore = 70,
                    joinOperator = ConditionLogic.OR
                )
            ),
            fundamentalScoreEnabled = true,
            fundamentalTiers = listOf(
                FundamentalQualityTier.ABOVE_AVERAGE,
                FundamentalQualityTier.GOOD,
                FundamentalQualityTier.VERY_GOOD,
                FundamentalQualityTier.EXCELLENT
            ),
            downFrom52WHighEnabled = true,
            upFrom52WLowEnabled = true
        )

        assertTrue("15m TS=52 satisfies 15m>=50 OR Daily>=70", ScreenerEvaluator.evaluateConditionConfig(stockPassesM15WithVol, cfg))
        assertTrue("Daily TS=74 satisfies 15m>=50 OR Daily>=70", ScreenerEvaluator.evaluateConditionConfig(stockPassesDailyWithVol, cfg))
        assertTrue("TS=38 on both fails", !ScreenerEvaluator.evaluateConditionConfig(stockFailsBothTsWithVol, cfg))

        // Flip second TS rule joinOperator from OR to AND -> only passes if BOTH 15m>=50 AND Daily>=70
        val strictTsCfg = cfg.copy(
            technicalScoreRules = cfg.technicalScoreRules.map {
                if (it.id == "r2") it.copy(joinOperator = ConditionLogic.AND) else it
            }
        )
        assertTrue("Only 15m passing should fail when joined with AND", !ScreenerEvaluator.evaluateConditionConfig(stockPassesM15WithVol, strictTsCfg))
        val stockPassesBoth = base.copy(
            candlesByTimeframe = mapOf(ChartTimeframe.D1 to dailyOhlcForVol),
            technicalsByTimeframe = mapOf(
                ChartTimeframe.M15 to m15Ts52,
                ChartTimeframe.D1 to d1Ts74
            )
        )
        assertTrue("Passing both 15m>=50 AND Daily>=70 should pass", ScreenerEvaluator.evaluateConditionConfig(stockPassesBoth, strictTsCfg))

        // Higher multiplier (3x) fails since 250k <= 3 * 100k
        val strictVolCfg = cfg.copy(
            volumeRules = cfg.volumeRules.map { it.copy(multiplier = 3.0) }
        )
        assertTrue("Should fail when 250k <= 3x 100k SMA", !ScreenerEvaluator.evaluateConditionConfig(stockPassesM15WithVol, strictVolCfg))

        // Evaluate joined conditions precedence: (T AND F) OR (T AND T) == true
        assertTrue(
            ScreenerEvaluator.evaluateJoinedConditions(
                listOf(
                    true to ConditionLogic.AND,
                    false to ConditionLogic.AND,
                    true to ConditionLogic.OR,
                    true to ConditionLogic.AND
                )
            )
        )
    }

    @Test
    fun `intraday and weekly candle resamplers produce accurate OHLCV aggregates`() {
        // 3 consecutive 5m bars starting at 09:15 IST (03:45 UTC on 2023-11-15 -> 1700019900L)
        val openUtc = 1700019900L
        val bars5m = listOf(
            OhlcCandle(openUtc, open = 100.0, high = 102.0, low = 99.0, close = 101.0, volume = 1_000L),
            OhlcCandle(openUtc + 300L, open = 101.0, high = 104.0, low = 100.0, close = 103.0, volume = 2_000L),
            OhlcCandle(openUtc + 600L, open = 103.0, high = 105.0, low = 102.0, close = 104.5, volume = 1_500L),
            OhlcCandle(openUtc + 900L, open = 104.5, high = 106.0, low = 103.5, close = 105.0, volume = 3_000L)
        )

        val bars15m = TechnicalIndicators.resampleIntradayCandles(bars5m, 900L)
        assertEquals(2, bars15m.size)
        assertEquals(100.0, bars15m[0].open, 0.01)
        assertEquals(105.0, bars15m[0].high, 0.01)
        assertEquals(99.0, bars15m[0].low, 0.01)
        assertEquals(104.5, bars15m[0].close, 0.01)
        assertEquals(4_500L, bars15m[0].volume)
        assertEquals(3_000L, bars15m[1].volume)

        // Weekly resampling across two weeks
        val week1Mon = openUtc
        val week1Tue = openUtc + 86400L
        val week2Mon = openUtc + 7L * 86400L
        val dailyBars = listOf(
            OhlcCandle(week1Mon, 100.0, 105.0, 98.0, 102.0, 10_000L),
            OhlcCandle(week1Tue, 102.0, 108.0, 101.0, 107.0, 12_000L),
            OhlcCandle(week2Mon, 107.0, 112.0, 106.0, 110.0, 15_000L)
        )
        val weeklyBars = TechnicalIndicators.resampleWeeklyCandles(dailyBars)
        assertEquals(2, weeklyBars.size)
        assertEquals(22_000L, weeklyBars[0].volume)
        assertEquals(107.0, weeklyBars[0].close, 0.01)
        assertEquals(15_000L, weeklyBars[1].volume)
    }

    @Test
    fun `market universe symbols and screener output are strictly unique with no duplicate keys`() {
        val allSymbols = MarketUniverse.stocks.map { it.symbol }
        assertEquals("MarketUniverse.stocks must have unique symbols", allSymbols.size, allSymbols.distinct().size)

        val defaultCfg = ScreenerConditionConfig()
        val volIds = defaultCfg.volumeRules.map { it.id }
        val tsIds = defaultCfg.technicalScoreRules.map { it.id }
        assertEquals("Volume rule IDs must be unique", volIds.size, volIds.distinct().size)
        assertEquals("Technical score rule IDs must be unique", tsIds.size, tsIds.distinct().size)

        val cholafin = sampleStock("CHOLAFIN", marketCapCr = 114000L, changePct = 1.9, volWeekPct = 42.0)
        val reliance = sampleStock("RELIANCE", marketCapCr = 1785000L, changePct = 2.5, volWeekPct = 55.0)
        val duplicatedInput = listOf(cholafin, reliance, cholafin.copy(changePercent = 2.1))
        val evaluated = ScreenerEvaluator.filterAndSort(duplicatedInput, ScreenerCriteria())
        assertEquals(
            "ScreenerEvaluator must never return duplicate stock keys",
            evaluated.size,
            evaluated.map { it.metadata.symbol }.distinct().size
        )
    }

    @Test
    fun `scanner parser captures all NSE and BSE stocks with MCap over 1000 Cr and deduplicates dual listings`() {
        val dummyDao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = flowOf(emptyList())
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = emptyList()
            override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> = flowOf(null)
            override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {}
            override suspend fun upsertStock(item: StockSnapshotEntity) {}
            override suspend fun clearAllStocks() {}
            override fun observeAllIndices() = flowOf(emptyList<com.example.data.local.IndexSnapshotEntity>())
            override suspend fun getStocksBySymbols(symbols: List<String>): List<com.example.data.local.StockSnapshotEntity> = emptyList()
            override suspend fun updatePerf3y(symbol: String, perf3y: Double) {}
            override suspend fun clearAllCandleBlobs() {}
            override suspend fun upsertIndices(items: List<com.example.data.local.IndexSnapshotEntity>) {}
        }
        val repo = MarketRepository(NetworkModule.yahooFinanceApi, dummyDao)

        fun fakeRow(
            ticker: String,
            exchange: String,
            close: Double,
            mcapCr: Long,
            recAll15m: Double = 0.65,
            recAllDaily: Double = 0.25
        ): TradingViewScanRow {
            val cols = MutableList<Any?>(ScannerColumns.all.size) { null }
            cols[ScannerColumns.NAME] = ticker
            cols[ScannerColumns.DESCRIPTION] = "$ticker Ltd"
            cols[ScannerColumns.EXCHANGE] = exchange
            cols[ScannerColumns.SECTOR] = "Technology Services"
            cols[ScannerColumns.CLOSE] = close
            cols[ScannerColumns.OPEN] = close * 0.99
            cols[ScannerColumns.HIGH] = close * 1.02
            cols[ScannerColumns.LOW] = close * 0.98
            cols[ScannerColumns.CHANGE_PCT] = 1.5
            cols[ScannerColumns.VOLUME] = 250_000.0
            cols[ScannerColumns.MARKET_CAP_BASIC] = mcapCr.toDouble() * 10_000_000.0
            cols[ScannerColumns.PRICE_52W_HIGH] = close * 1.25
            cols[ScannerColumns.PRICE_52W_LOW] = close * 0.70
            cols[ScannerColumns.AVG_VOL_10D] = 100_000.0
            cols[ScannerColumns.AVG_VOL_30D] = 95_000.0
            cols[ScannerColumns.VOL_1W] = 480_000.0
            cols[ScannerColumns.REL_VOL_10D] = 2.5
            cols[ScannerColumns.REC_ALL_DAILY] = recAllDaily
            cols[ScannerColumns.REC_ALL_15M] = recAll15m
            return TradingViewScanRow(s = "$exchange:$ticker", d = cols)
        }

        // Simulate 1,600 unique NSE + BSE companies (with dual-listed BSE duplicates and micro-caps)
        val rows = buildList {
            // Dual listed on both BSE and NSE -> must keep NSE once
            add(fakeRow("TCS", "BSE", close = 3900.0, mcapCr = 1_400_000L))
            add(fakeRow("TCS", "NSE", close = 3905.0, mcapCr = 1_400_000L))
            // BSE-exclusive midcap > 1000 Cr -> must retain as .BO
            add(fakeRow("BSEONLY", "BSE", close = 450.0, mcapCr = 3_200L))
            // Microcap < 1000 Cr
            add(fakeRow("TINYCAP", "BSE", close = 25.0, mcapCr = 250L))
            // Bulk 1,598 NSE & BSE stocks > 1000 Cr beyond the old 63 hardcoded stocks
            for (i in 1..1598) {
                val exch = if (i % 4 == 0) "BSE" else "NSE"
                add(fakeRow("STK$i", exch, close = 100.0 + i, mcapCr = 1_500L + i))
            }
        }

        val parsed = repo.parseScannerRows(rows, ChartTimeframe.M5, 1_700_000_000_000L)
        assertEquals("TCS dual-listing must deduplicate to 1 entry", 1, parsed.count { it.ticker == "TCS" })
        assertEquals("TCS must prefer NSE listing", "TCS.NS", parsed.first { it.ticker == "TCS" }.symbol)
        assertEquals("BSE-exclusive stock must retain .BO symbol", "BSEONLY.BO", parsed.first { it.ticker == "BSEONLY" }.symbol)
        assertEquals(1_601, parsed.size)
        assertTrue("Expected >= 1600 stocks with MCap > 1000 Cr", parsed.count { it.marketCapCr > 1_000L } >= 1_600)

        val summary15m = TechnicalIndicators.fromScannerRecommendation(
            recAll = 0.65,
            lastPrice = 100.0,
            dayHigh = 102.0,
            dayLow = 98.0,
            previousClose = 99.0,
            volumeVsWeekAvgPercent = 150.0
        )
        assertEquals(ScoreRating.STRONG_BUY, summary15m.technicalRating)
        assertTrue(summary15m.technicalScore >= 75)
    }

    @Test
    fun `moving average bitmask and screener evaluate Close above EMA SMA and crossovers across timeframes`() {
        // Ascending bullish alignment for EMA(5..200) and Close > all except SMA200
        val emas15m = listOf(118.0, 115.0, 112.0, 108.0, 104.0, 100.0, 95.0)
        val smas15m = listOf(117.0, 114.0, 110.0, 107.0, 103.0, 99.0, 125.0)
        val mask15m = MovingAverageBitmask.encode(close = 120.0, emas = emas15m, smas = smas15m)

        assertTrue(MovingAverageBitmask.hasData(mask15m))
        assertTrue(MovingAverageBitmask.isCloseAbove(mask15m, MovingAverageType.EMA, MovingAveragePeriod.P5))
        assertTrue(MovingAverageBitmask.isCloseAbove(mask15m, MovingAverageType.EMA, MovingAveragePeriod.P200))
        assertTrue(MovingAverageBitmask.isCloseAbove(mask15m, MovingAverageType.SMA, MovingAveragePeriod.P50))
        assertTrue(!MovingAverageBitmask.isCloseAbove(mask15m, MovingAverageType.SMA, MovingAveragePeriod.P200))
        assertTrue(MovingAverageBitmask.isFastAboveSlow(mask15m, MovingAverageType.EMA, MovingAveragePeriod.P5, MovingAveragePeriod.P10))
        assertTrue(MovingAverageBitmask.isFastAboveSlow(mask15m, MovingAverageType.EMA, MovingAveragePeriod.P10, MovingAveragePeriod.P20))
        assertTrue(MovingAverageBitmask.isFastAboveSlow(mask15m, MovingAverageType.EMA, MovingAveragePeriod.P50, MovingAveragePeriod.P200))

        // Daily: bearish alignment (EMA 5 < EMA 10), Close below EMA 20
        val emasD1 = listOf(102.0, 106.0, 110.0, 112.0, 115.0, 118.0, 120.0)
        val smasD1 = listOf(101.0, 105.0, 109.0, 111.0, 114.0, 117.0, 121.0)
        val maskD1 = MovingAverageBitmask.encode(close = 104.0, emas = emasD1, smas = smasD1)

        val rising15m = (0 until 30).map { i ->
            val c = 100.0 + i * 2.0
            OhlcCandle(1_700_000_000L + i * 900L, c - 1.0, c + 1.0, c - 1.5, c, 10_000L)
        }
        val stock = sampleStock("TATAMOTORS", marketCapCr = 250_000L, changePct = 2.1, volWeekPct = 40.0)
            .copy(
                candlesByTimeframe = mapOf(ChartTimeframe.M15 to rising15m),
                maSignalsByTimeframe = mapOf(
                    ChartTimeframe.M15 to mask15m,
                    ChartTimeframe.D1 to maskD1
                )
            )

        // 15m Current Close > Previous EMA(20) AND 15m EMA 5>10 & 10>20 -> should pass
        val cfgPass15m = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = true,
            priceVsMaEnabled = true,
            priceVsMaRules = listOf(
                PriceVsMaConditionRule(
                    id = "r_pma_1",
                    timeframe = ChartTimeframe.M15,
                    maType = MovingAverageType.EMA,
                    period = 20,
                    leftOperand = com.example.domain.model.PriceMaOperand.CURRENT_CLOSE,
                    rightOperand = com.example.domain.model.PriceMaOperand.PREVIOUS_MA,
                    joinOperator = ConditionLogic.AND
                )
            ),
            maCrossEnabled = true,
            maCrossRules = listOf(
                MaCrossConditionRule(
                    id = "r_mac_1",
                    timeframe = ChartTimeframe.M15,
                    maType = MovingAverageType.EMA,
                    pairs = listOf(MovingAverageCrossPair.P5_GT_10, MovingAverageCrossPair.P10_GT_20),
                    innerJoin = ConditionLogic.AND
                )
            )
        )
        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stock, cfgPass15m))

        // Require Daily EMA 5 > EMA 10 with AND -> must fail since Daily is bearish
        val cfgFailDaily = cfgPass15m.copy(
            maCrossRules = listOf(
                MaCrossConditionRule(
                    id = "r_mac_2",
                    timeframe = ChartTimeframe.D1,
                    maType = MovingAverageType.EMA,
                    pairs = listOf(MovingAverageCrossPair.P5_GT_10),
                    innerJoin = ConditionLogic.AND
                )
            )
        )
        assertTrue(!ScreenerEvaluator.evaluateConditionConfig(stock, cfgFailDaily))
    }

    @Test
    fun `scanner row parser encodes EMA and SMA bitmasks per timeframe`() {
        val dummyDao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = flowOf(emptyList())
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = emptyList()
            override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> = flowOf(null)
            override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {}
            override suspend fun upsertStock(item: StockSnapshotEntity) {}
            override suspend fun clearAllStocks() {}
            override fun observeAllIndices() = flowOf(emptyList<com.example.data.local.IndexSnapshotEntity>())
            override suspend fun getStocksBySymbols(symbols: List<String>): List<com.example.data.local.StockSnapshotEntity> = emptyList()
            override suspend fun updatePerf3y(symbol: String, perf3y: Double) {}
            override suspend fun clearAllCandleBlobs() {}
            override suspend fun upsertIndices(items: List<com.example.data.local.IndexSnapshotEntity>) {}
        }
        val repo = MarketRepository(NetworkModule.yahooFinanceApi, dummyDao)

        val cols = MutableList<Any?>(ScannerColumns.all.size) { null }
        cols[ScannerColumns.NAME] = "UNOMINDA"
        cols[ScannerColumns.DESCRIPTION] = "Uno Minda Limited"
        cols[ScannerColumns.EXCHANGE] = "NSE"
        cols[ScannerColumns.SECTOR] = "Consumer Durables"
        cols[ScannerColumns.CLOSE] = 1380.0
        cols[ScannerColumns.MARKET_CAP_BASIC] = 79_000.0 * 10_000_000.0

        // Daily (block 0): EMA 5..200 descending below close (1370..1200)
        val dailyStart = ScannerColumns.maBlockStart(0)
        val emaVals = listOf(1370.0, 1360.0, 1340.0, 1320.0, 1290.0, 1250.0, 1200.0)
        emaVals.forEachIndexed { idx, v -> cols[dailyStart + idx] = v }

        val parsed = repo.parseScannerRows(
            listOf(TradingViewScanRow("NSE:UNOMINDA", cols)),
            ChartTimeframe.M5,
            1_700_000_000_000L
        )
        assertEquals(1, parsed.size)
        val entity = parsed.single()
        assertTrue(MovingAverageBitmask.isCloseAbove(entity.maBitsD1, MovingAverageType.EMA, MovingAveragePeriod.P200))
        assertTrue(MovingAverageBitmask.isFastAboveSlow(entity.maBitsD1, MovingAverageType.EMA, MovingAveragePeriod.P5, MovingAveragePeriod.P10))
        assertTrue(MovingAverageBitmask.isFastAboveSlow(entity.maBitsD1, MovingAverageType.EMA, MovingAveragePeriod.P10, MovingAveragePeriod.P20))
    }

    @Test
    fun `tradingview consensus formula scores uptrend Buy or Strong Buy, downtrend Sell or Strong Sell, and flat Neutral`() {
        val uptrendCandles = (1..60).map { i ->
            val close = 100.0 + i * 2.0 + if (i % 4 == 0) -0.8 else 0.4
            OhlcCandle(
                timestampSec = 1_700_000_000L + i * 86400L,
                open = close - 1.2,
                high = close + 1.5,
                low = close - 1.8,
                close = close,
                volume = 100_000L + i * 1_000L
            )
        }
        val recUp = TechnicalIndicators.computeTradingViewRecommendAll(
            candles = uptrendCandles,
            lastPrice = uptrendCandles.last().close
        )
        val tsUp = TechnicalIndicators.scoreFromRecommendAll(recUp)
        assertTrue("Uptrend TradingView Recommend.All must be bullish (>0.1), was $recUp", recUp >= 0.1)
        assertTrue("Uptrend TS must be >= 60 (Buy/SB), was $tsUp", tsUp >= 60)

        val downtrendCandles = (1..60).map { i ->
            val close = 300.0 - i * 2.0 + if (i % 4 == 0) 0.8 else -0.4
            OhlcCandle(
                timestampSec = 1_700_000_000L + i * 86400L,
                open = close + 1.2,
                high = close + 1.8,
                low = close - 1.5,
                close = close,
                volume = 100_000L + i * 1_000L
            )
        }
        val recDown = TechnicalIndicators.computeTradingViewRecommendAll(
            candles = downtrendCandles,
            lastPrice = downtrendCandles.last().close
        )
        val tsDown = TechnicalIndicators.scoreFromRecommendAll(recDown)
        assertTrue("Downtrend TradingView Recommend.All must be bearish (<-0.1), was $recDown", recDown <= -0.1)
        assertTrue("Downtrend TS must be <= 40 (Sell/SS), was $tsDown", tsDown <= 40)

        val flatCandles = (1..60).map { i ->
            val close = 200.0 + if (i % 2 == 0) 0.1 else -0.1
            OhlcCandle(
                timestampSec = 1_700_000_000L + i * 86400L,
                open = 200.0,
                high = 200.5,
                low = 199.5,
                close = close,
                volume = 100_000L
            )
        }
        val recFlat = TechnicalIndicators.computeTradingViewRecommendAll(
            candles = flatCandles,
            lastPrice = 200.0
        )
        val tsFlat = TechnicalIndicators.scoreFromRecommendAll(recFlat)
        assertTrue("Flat market TS should stay near Neutral (40..60), was $tsFlat", tsFlat in 40..60)
    }

    @Test
    fun `fundamental scorer evaluates Sales Profit EPS and EBITDA across QoQ QYoY TTM YoY plus ROIC margins and leverage`() {
        val highQualityGrowth = FundamentalScorer.evaluate(
            FundamentalMetrics(
                qoqGrowthPct = 11.0,
                qoqYoyGrowthPct = 22.0,
                ttmGrowthPct = 24.0,
                yoyGrowthPct = 20.0,
                peRatio = 22.0,
                roePct = 24.0,
                salesQoqGrowthPct = 9.0,
                salesQoqYoyGrowthPct = 18.0,
                salesTtmGrowthPct = 21.0,
                salesYoyGrowthPct = 19.0,
                profitQoqGrowthPct = 14.0,
                profitQoqYoyGrowthPct = 26.0,
                profitTtmGrowthPct = 28.0,
                profitYoyGrowthPct = 24.0,
                epsQoqGrowthPct = 12.0,
                epsQoqYoyGrowthPct = 25.0,
                epsTtmGrowthPct = 27.0,
                epsYoyGrowthPct = 22.0,
                ebitdaQoqGrowthPct = 11.0,
                ebitdaQoqYoyGrowthPct = 21.0,
                ebitdaTtmGrowthPct = 23.0,
                ebitdaYoyGrowthPct = 20.0,
                roicPct = 25.0,
                debtToEquity = 0.15,
                operatingMarginPct = 24.0,
                netMarginPct = 17.0
            )
        )
        assertTrue("Strong 4x4 growth + quality should score >= 85 (Excellent)", highQualityGrowth.fundamentalScore >= 85)
        assertEquals(ScoreRating.STRONG_BUY, highQualityGrowth.fundamentalRating)

        val shrinkingLeveraged = FundamentalScorer.evaluate(
            FundamentalMetrics(
                qoqGrowthPct = -6.0,
                qoqYoyGrowthPct = -8.0,
                ttmGrowthPct = -5.0,
                yoyGrowthPct = -7.0,
                peRatio = 85.0,
                roePct = 4.5,
                salesQoqGrowthPct = -4.0,
                salesQoqYoyGrowthPct = -6.0,
                salesTtmGrowthPct = -3.0,
                salesYoyGrowthPct = -5.0,
                profitQoqGrowthPct = -12.0,
                profitQoqYoyGrowthPct = -15.0,
                profitTtmGrowthPct = -10.0,
                profitYoyGrowthPct = -14.0,
                epsQoqGrowthPct = -11.0,
                epsQoqYoyGrowthPct = -16.0,
                epsTtmGrowthPct = -9.0,
                epsYoyGrowthPct = -12.0,
                ebitdaQoqGrowthPct = -8.0,
                ebitdaQoqYoyGrowthPct = -11.0,
                ebitdaTtmGrowthPct = -7.0,
                ebitdaYoyGrowthPct = -9.0,
                roicPct = 3.5,
                debtToEquity = 2.4,
                operatingMarginPct = 2.0,
                netMarginPct = 0.5
            )
        )
        assertTrue("Shrinking leveraged fundamentals must score Sell/Strong Sell (<= 25), was ${shrinkingLeveraged.fundamentalScore}", shrinkingLeveraged.fundamentalScore <= 25)
        assertEquals(ScoreRating.STRONG_SELL, shrinkingLeveraged.fundamentalRating)
    }

    @Test
    fun `scanner parser populates Sales Profit EPS EBITDA growth and ROIC DE margin columns`() {
        val dummyDao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = flowOf(emptyList())
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = emptyList()
            override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> = flowOf(null)
            override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {}
            override suspend fun upsertStock(item: StockSnapshotEntity) {}
            override suspend fun clearAllStocks() {}
            override fun observeAllIndices() = flowOf(emptyList<com.example.data.local.IndexSnapshotEntity>())
            override suspend fun getStocksBySymbols(symbols: List<String>): List<com.example.data.local.StockSnapshotEntity> = emptyList()
            override suspend fun updatePerf3y(symbol: String, perf3y: Double) {}
            override suspend fun clearAllCandleBlobs() {}
            override suspend fun upsertIndices(items: List<com.example.data.local.IndexSnapshotEntity>) {}
        }
        val repo = MarketRepository(NetworkModule.yahooFinanceApi, dummyDao)

        val cols = MutableList<Any?>(ScannerColumns.all.size) { null }
        cols[ScannerColumns.NAME] = "PERSISTENT"
        cols[ScannerColumns.DESCRIPTION] = "Persistent Systems Ltd"
        cols[ScannerColumns.EXCHANGE] = "NSE"
        cols[ScannerColumns.CLOSE] = 5200.0
        cols[ScannerColumns.MARKET_CAP_BASIC] = 80_000.0 * 10_000_000.0
        cols[ScannerColumns.PE_TTM] = 42.0
        cols[ScannerColumns.ROE] = 27.5
        cols[ScannerColumns.REV_YOY_TTM] = 19.0
        cols[ScannerColumns.EPS_YOY_TTM] = 24.0
        cols[ScannerColumns.EPS_YOY_FQ] = 26.0
        cols[ScannerColumns.EPS_QOQ_FQ] = 8.0
        cols[ScannerColumns.SALES_QOQ_FQ] = 5.0
        cols[ScannerColumns.SALES_YOY_FQ] = 20.0
        cols[ScannerColumns.SALES_YOY_FY] = 18.0
        cols[ScannerColumns.PROFIT_QOQ_FQ] = 9.0
        cols[ScannerColumns.PROFIT_YOY_FQ] = 25.0
        cols[ScannerColumns.PROFIT_YOY_TTM] = 23.0
        cols[ScannerColumns.PROFIT_YOY_FY] = 21.0
        cols[ScannerColumns.EPS_YOY_FY] = 22.0
        cols[ScannerColumns.EBITDA_QOQ_FQ] = 7.0
        cols[ScannerColumns.EBITDA_YOY_FQ] = 21.0
        cols[ScannerColumns.EBITDA_YOY_TTM] = 20.0
        cols[ScannerColumns.EBITDA_YOY_FY] = 19.0
        cols[ScannerColumns.ROIC] = 24.0
        cols[ScannerColumns.DEBT_TO_EQUITY] = 0.08
        cols[ScannerColumns.OPERATING_MARGIN_TTM] = 16.5
        cols[ScannerColumns.NET_MARGIN_TTM] = 12.2

        val entity = repo.parseScannerRows(
            listOf(TradingViewScanRow("NSE:PERSISTENT", cols)),
            ChartTimeframe.M5,
            1_700_000_000_000L
        ).single()

        assertEquals(5.0, entity.salesQoqGrowthPct!!, 0.01)
        assertEquals(20.0, entity.salesQoqYoyGrowthPct!!, 0.01)
        assertEquals(19.0, entity.salesTtmGrowthPct!!, 0.01)
        assertEquals(18.0, entity.salesYoyGrowthPct!!, 0.01)
        assertEquals(23.0, entity.profitTtmGrowthPct!!, 0.01)
        assertEquals(22.0, entity.epsYoyGrowthPct!!, 0.01)
        assertEquals(20.0, entity.ebitdaTtmGrowthPct!!, 0.01)
        assertEquals(24.0, entity.roicPct!!, 0.01)
        assertEquals(0.08, entity.debtToEquity!!, 0.001)
        assertEquals(16.5, entity.operatingMarginPct!!, 0.01)
        assertEquals(12.2, entity.netMarginPct!!, 0.01)
        // Composite means: TTM = (19 + 23 + 24 + 20) / 4 = 21.5
        assertEquals(21.5, entity.ttmGrowthPct, 0.01)
        // YoY = (18 + 21 + 22 + 19) / 4 = 20.0
        assertEquals(20.0, entity.yoyGrowthPct, 0.01)
    }

    @Test
    fun `screener evaluator handles user example multi-TS rating AND ANY 2 of 3 Volume Surge thresholds`() {
        val sbSurge220 = sampleStock("SBSURGE220", marketCapCr = 50_000L, changePct = 3.0, volWeekPct = 220.0)
            .let { it.copy(technicals = it.technicals.copy(technicalScore = 84, technicalRating = ScoreRating.STRONG_BUY)) }
        val buySurge120 = sampleStock("BUYSURGE120", marketCapCr = 50_000L, changePct = 2.0, volWeekPct = 120.0)
            .let { it.copy(technicals = it.technicals.copy(technicalScore = 68, technicalRating = ScoreRating.BUY)) }
        val buySurge65Only = sampleStock("BUYSURGE65", marketCapCr = 50_000L, changePct = 1.5, volWeekPct = 65.0)
            .let { it.copy(technicals = it.technicals.copy(technicalScore = 66, technicalRating = ScoreRating.BUY)) }
        val neutralSurge250 = sampleStock("NEUTRALSURGE250", marketCapCr = 50_000L, changePct = 0.5, volWeekPct = 250.0)
            .let { it.copy(technicals = it.technicals.copy(technicalScore = 50, technicalRating = ScoreRating.NEUTRAL)) }

        fun withDailyVol(stock: IntradayStock, currVol: Long, priorVol: Long = 100_000L): IntradayStock {
            val bars = (0 until 22).map { i ->
                OhlcCandle(
                    timestampSec = 1_700_000_000L + i * 86_400L,
                    open = 100.0,
                    high = 105.0,
                    low = 98.0,
                    close = 102.0,
                    volume = if (i == 21) currVol else priorVol
                )
            }
            return stock.copy(candlesByTimeframe = mapOf(ChartTimeframe.D1 to bars))
        }

        val cfg = ScreenerConditionConfig(
            isCustomized = true,
            overallMatchMode = com.example.domain.model.ConditionMatchMode.ALL,
            marketCapEnabled = true,
            marketCapMin = MarketCapMinFilter.ABOVE_1000_CR,
            technicalScoreEnabled = true,
            technicalScoreJoin = ConditionLogic.AND,
            technicalScoreRules = listOf(
                TechnicalScoreConditionRule(
                    id = "ts_1",
                    timeframe = ChartTimeframe.M5,
                    ratings = listOf(ScoreRating.STRONG_BUY, ScoreRating.BUY),
                    minScore = null
                )
            ),
            volumeEnabled = true,
            volumeJoin = ConditionLogic.AND,
            volumeRules = listOf(
                VolumeConditionRule(
                    id = "vol_1",
                    candlesAgo = 1,
                    smaPeriod = 20,
                    multiplier = 2.0,
                    timeframe = ChartTimeframe.D1,
                    joinOperator = ConditionLogic.AND,
                    enabled = true
                )
            )
        )

        val result = ScreenerEvaluator.filterAndSort(
            listOf(
                withDailyVol(sbSurge220, 320_000L),
                withDailyVol(buySurge120, 225_000L),
                withDailyVol(buySurge65Only, 165_000L),
                withDailyVol(neutralSurge250, 350_000L)
            ),
            ScreenerCriteria(conditionConfig = cfg)
        )
        assertEquals(setOf("SBSURGE220", "BUYSURGE120"), result.map { it.metadata.ticker }.toSet())
    }

    @Test
    fun `screener evaluator supports Match ALL, Match ANY, and Match at least N across Market Cap, Price Range, Sector, and RSI`() {
        val itLargeLowPrice = sampleStock("ITLOW", marketCapCr = 120_000L, changePct = 2.5, volWeekPct = 80.0, sector = "IT", lastPrice = 240.0)
            .let {
                it.copy(
                    metadata = it.metadata.copy(marketCapCategory = MarketCapCategory.LARGE),
                    technicals = it.technicals.copy(rsi14 = 64.0, isMacdBullish = true)
                )
            }
        val bankMidMidPrice = sampleStock("BANKMID", marketCapCr = 18_000L, changePct = 1.0, volWeekPct = 10.0, sector = "Banking", lastPrice = 850.0)
            .let {
                it.copy(
                    metadata = it.metadata.copy(marketCapCategory = MarketCapCategory.MID),
                    technicals = it.technicals.copy(rsi14 = 45.0, isMacdBullish = false)
                )
            }
        val pharmaSmallHighPrice = sampleStock("PHARMAHI", marketCapCr = 2_000L, changePct = -1.2, volWeekPct = -15.0, sector = "Pharma", lastPrice = 3_200.0)
            .let {
                it.copy(
                    metadata = it.metadata.copy(marketCapCategory = MarketCapCategory.SMALL),
                    technicals = it.technicals.copy(rsi14 = 30.0, isMacdBullish = false)
                )
            }

        val cfg = ScreenerConditionConfig(
            isCustomized = true,
            overallMatchMode = com.example.domain.model.ConditionMatchMode.AT_LEAST_N,
            overallMinMatchCount = 2,
            marketCapEnabled = true,
            marketCapMin = MarketCapMinFilter.ABOVE_25000_CR,
            marketCapCategories = listOf(MarketCapCategory.LARGE),
            priceRangeEnabled = true,
            priceRanges = listOf(com.example.domain.model.PriceRangeFilter.FROM_100_TO_500),
            sectorEnabled = true,
            sectors = listOf("IT", "Banking"),
            rsiEnabled = true,
            rsiTimeframe = ChartTimeframe.M5,
            rsiZones = listOf(com.example.domain.model.RsiZone.OVERSOLD),
            macdEnabled = false
        )
        // Active sections = 4 (MCap, Price, Sector, RSI):
        // - ITLOW: passes MCap(True), Price(True), Sector(True), RSI(False) -> 3/4 >= 2 -> IN
        // - BANKMID: passes MCap(False), Price(False), Sector(True), RSI(False) -> 1/4 < 2 -> OUT
        // - PHARMAHI: passes MCap(False), Price(False), Sector(False), RSI(True) -> 1/4 < 2 -> OUT
        val atLeast2 = ScreenerEvaluator.filterAndSort(
            listOf(itLargeLowPrice, bankMidMidPrice, pharmaSmallHighPrice),
            ScreenerCriteria(conditionConfig = cfg)
        )
        assertEquals(listOf("ITLOW"), atLeast2.map { it.metadata.ticker })

        // Switch to Match ANY -> ITLOW (3) and BANKMID (Sector=Banking) and PHARMAHI (RSI=Oversold) all match >=1
        val anyMatch = ScreenerEvaluator.filterAndSort(
            listOf(itLargeLowPrice, bankMidMidPrice, pharmaSmallHighPrice),
            ScreenerCriteria(conditionConfig = cfg.copy(overallMatchMode = com.example.domain.model.ConditionMatchMode.ANY))
        )
        assertEquals(setOf("ITLOW", "BANKMID", "PHARMAHI"), anyMatch.map { it.metadata.ticker }.toSet())

        // Quick-filter criteria with Match at least N & saved screener round-trip
        val saved = ScreenerCriteria(
            screenerTab = GrowwScreenerTab.INTRADAY,
            conditionMatchMode = com.example.domain.model.ConditionMatchMode.AT_LEAST_N,
            minMatchCount = 2,
            selectedPriceRanges = setOf(com.example.domain.model.PriceRangeFilter.FROM_100_TO_500),
            selectedTsRatings = setOf(ScoreRating.STRONG_BUY, ScoreRating.BUY, ScoreRating.NEUTRAL),
            conditionConfig = cfg
        ).toSavedScreener(id = "scr_any_test", name = "Flex 2 of 4", createdAtMillis = 999L)
        val restored = saved.toCriteria()
        assertEquals(com.example.domain.model.ConditionMatchMode.AT_LEAST_N, restored.conditionMatchMode)
        assertEquals(2, restored.minMatchCount)
        assertEquals(setOf(com.example.domain.model.PriceRangeFilter.FROM_100_TO_500), restored.selectedPriceRanges)
        assertEquals(setOf(ScoreRating.STRONG_BUY, ScoreRating.BUY, ScoreRating.NEUTRAL), restored.selectedTsRatings)
        assertEquals(cfg, restored.conditionConfig)
    }

    private fun sampleStock(
        ticker: String,
        marketCapCr: Long,
        changePct: Double,
        volWeekPct: Double,
        sector: String = "IT",
        isMostBought: Boolean = false,
        mostBoughtRank: Int = Int.MAX_VALUE,
        mtfLeverage: Int? = null,
        volume: Long = 100_000L,
        lastPrice: Double = 100.0 + changePct
    ): IntradayStock {
        val fm = FundamentalMetrics(5.0, 10.0, 10.0, 10.0, 20.0, 15.0)
        return IntradayStock(
            metadata = StockMetadata(
                symbol = "$ticker.NS",
                ticker = ticker,
                companyName = ticker,
                sector = sector,
                marketCapCategory = MarketCapCategory.MID,
                marketCapCr = marketCapCr,
                fundamentals = fm,
                isGrowwMostBought = isMostBought,
                mostBoughtRank = mostBoughtRank,
                mtfLeverage = mtfLeverage
            ),
            lastPrice = lastPrice,
            previousClose = 100.0,
            openPrice = 100.0,
            dayHigh = 105.0,
            dayLow = 99.0,
            week52High = 120.0,
            week52Low = 80.0,
            volume = volume,
            weekAvgVolume = 50_000L,
            volumeVsWeekAvgPercent = volWeekPct,
            downFrom52WHighPercent = -15.0,
            upFrom52WLowPercent = 25.0,
            change = changePct,
            changePercent = changePct,
            candles = emptyList(),
            technicals = TechnicalSummary(
                rsi14 = 55.0,
                macdLine = 1.0,
                macdSignal = 0.5,
                macdHistogram = 0.5,
                isMacdBullish = true,
                vwap = 100.0,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.0 + (volWeekPct / 100.0),
                pivots = PivotLevels(100.0, 102.0, 104.0, 98.0, 96.0),
                primarySignal = IntradaySignal.CONSOLIDATING,
                technicalScore = 65,
                technicalRating = ScoreRating.BUY
            ),
            fundamentalSummary = FundamentalScorer.evaluate(fm),
            lastUpdatedMillis = 0L
        )
    }

    private fun istEpochSec(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT+05:30"))
        cal.set(year, month - 1, day, hour, minute, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis / 1000L
    }

    @Test
    fun `price indicator formulas and monthly resampling match exact OHLC math`() {
        val candle = OhlcCandle(
            timestampSec = istEpochSec(2026, 11, 10, 9, 15),
            open = 100.0,
            high = 120.0,
            low = 90.0,
            close = 110.0,
            volume = 1_000L
        )
        assertEquals(105.0, PriceIndicatorCalculator.computeBarValue(candle, PriceIndicatorSource.HL2), 1e-6)
        assertEquals(320.0 / 3.0, PriceIndicatorCalculator.computeBarValue(candle, PriceIndicatorSource.HLC3), 1e-6)
        assertEquals(105.0, PriceIndicatorCalculator.computeBarValue(candle, PriceIndicatorSource.OHLC4), 1e-6)
        assertEquals(110.0, PriceIndicatorCalculator.computeBarValue(candle, PriceIndicatorSource.CLOSE), 1e-6)

        val octDay1 = OhlcCandle(istEpochSec(2026, 10, 5, 9, 15), 90.0, 102.0, 88.0, 98.0, 500L)
        val octDay2 = OhlcCandle(istEpochSec(2026, 10, 20, 9, 15), 98.0, 110.0, 95.0, 108.0, 700L)
        val novDay1 = OhlcCandle(istEpochSec(2026, 11, 4, 9, 15), 109.0, 115.0, 104.0, 112.0, 900L)
        val monthly = TechnicalIndicators.resampleMonthlyCandles(listOf(octDay1, octDay2, novDay1))

        assertEquals(2, monthly.size)
        assertEquals(90.0, monthly[0].open, 1e-6)
        assertEquals(110.0, monthly[0].high, 1e-6)
        assertEquals(88.0, monthly[0].low, 1e-6)
        assertEquals(108.0, monthly[0].close, 1e-6)
        assertEquals(1200L, monthly[0].volume)
        assertEquals(112.0, monthly[1].close, 1e-6)
    }

    @Test
    fun `price indicator completed candle filter excludes live forming candle by default`() {
        val t0 = istEpochSec(2026, 11, 13, 11, 0)  // 11:00..11:15 bucket
        val t1 = istEpochSec(2026, 11, 13, 11, 15) // 11:15..11:30 bucket (incomplete at 11:20)
        val intraday15m = listOf(
            OhlcCandle(t0, open = 100.0, high = 110.0, low = 98.0, close = 108.0, volume = 500L), // HL2=104, OHLC4=104
            OhlcCandle(t1, open = 108.0, high = 130.0, low = 105.0, close = 106.0, volume = 600L) // HL2=117.5 > OHLC4=112.25
        )
        // Reference time is 11:20 IST -> t1 is still forming!
        val refMidSession = istEpochSec(2026, 11, 13, 11, 20)
        val stock = sampleStock("CMPTEST", 50_000L, 1.0, 20.0).copy(
            lastUpdatedMillis = refMidSession * 1000L,
            candlesByPriceTimeframe = mapOf(PriceIndicatorTimeframe.M15 to intraday15m)
        )
        val rule = PriceIndicatorConditionRule(
            id = "pi_15m",
            left = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.M15, 1),
            operator = PriceComparisonOperator.GREATER_THAN,
            right = PriceIndicatorOperand(PriceIndicatorSource.OHLC4, PriceIndicatorTimeframe.M15, 1)
        )

        // Completed candles only -> uses t0 where HL2=104.0 and OHLC4=104.0 -> NOT strictly greater -> false
        assertFalse(PriceIndicatorCalculator.evaluateRule(stock, rule, defaultUseIncomplete = false, referenceTimeSec = refMidSession))
        // Include incomplete/live candle -> uses t1 where HL2=117.5 > OHLC4=112.25 -> true
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, rule, defaultUseIncomplete = true, referenceTimeSec = refMidSession))

        // After 15:35 IST close, t1 is completed so default evaluation also sees t1 -> true
        val refPostClose = istEpochSec(2026, 11, 13, 15, 35)
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, rule, defaultUseIncomplete = false, referenceTimeSec = refPostClose))
    }

    @Test
    fun `price indicator operators cross above below equal and multi-tf 20p comparisons`() {
        // Build 21 completed daily bars (Oct 12..Nov 11, 2026) and 2 weekly bars
        val dailyCandles = (0 until 21).map { idx ->
            val day = 1 + idx
            val base = 100.0 + idx * 1.0
            val closeVal = when (idx) {
                19 -> 95.0 // previous bar: below HL2(119.5) and below 20p HL2
                20 -> 140.0 // current bar: crosses strongly above HL2 & 20p HL2 & Weekly Close
                else -> base
            }
            OhlcCandle(
                timestampSec = istEpochSec(2026, 10, day, 9, 15),
                open = base,
                high = base + 5.0,
                low = base - 5.0,
                close = closeVal,
                volume = 1_000L
            )
        }
        val weeklyCandles = listOf(
            OhlcCandle(istEpochSec(2026, 10, 5, 9, 15), 90.0, 100.0, 88.0, 98.0, 5_000L),
            OhlcCandle(istEpochSec(2026, 10, 12, 9, 15), 98.0, 118.0, 95.0, 115.0, 6_000L)
        )
        val refAfterAll = istEpochSec(2026, 10, 25, 16, 0)
        val stock = sampleStock("PROMPTEX", 40_000L, 2.0, 50.0).copy(
            lastUpdatedMillis = refAfterAll * 1000L,
            candlesByPriceTimeframe = mapOf(
                PriceIndicatorTimeframe.D1 to dailyCandles,
                PriceIndicatorTimeframe.W1 to weeklyCandles
            )
        )

        // 1. Daily Close > Daily HL2 (140 > 120)
        assertTrue(
            PriceIndicatorCalculator.evaluateRule(
                stock,
                PriceIndicatorConditionRule(
                    id = "r1",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1)
                ),
                defaultUseIncomplete = false,
                referenceTimeSec = refAfterAll
            )
        )

        // 2. Daily Close Crosses Above Daily HL2 (prev Close 95 <= prev HL2 119, cur Close 140 > cur HL2 120)
        assertTrue(
            PriceIndicatorCalculator.evaluateRule(
                stock,
                PriceIndicatorConditionRule(
                    id = "r2",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.CROSSES_ABOVE,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1)
                ),
                defaultUseIncomplete = false,
                referenceTimeSec = refAfterAll
            )
        )

        // 3. Daily HL2 Crosses Below Daily Close (equivalent inverse of Crosses Above: prev HL2 119 >= 95, cur HL2 120 < 140)
        assertTrue(
            PriceIndicatorCalculator.evaluateRule(
                stock,
                PriceIndicatorConditionRule(
                    id = "r3",
                    left = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.CROSSES_BELOW,
                    right = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1)
                ),
                defaultUseIncomplete = false,
                referenceTimeSec = refAfterAll
            )
        )

        // 4. Daily HLC3 > Weekly Close (Daily HLC3 = (125+115+140)/3 = 126.67 > Weekly Close = 115.0)
        assertTrue(
            PriceIndicatorCalculator.evaluateRule(
                stock,
                PriceIndicatorConditionRule(
                    id = "r4",
                    left = PriceIndicatorOperand(PriceIndicatorSource.HLC3, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.W1, 1)
                ),
                defaultUseIncomplete = false,
                referenceTimeSec = refAfterAll
            )
        )

        // 5. Daily Close > 20-period HL2 (140 > average of last 20 HL2s = 110.5)
        assertTrue(
            PriceIndicatorCalculator.evaluateRule(
                stock,
                PriceIndicatorConditionRule(
                    id = "r5",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 20)
                ),
                defaultUseIncomplete = false,
                referenceTimeSec = refAfterAll
            )
        )

        // 6. Equal To within epsilon (HL2 == HL2) and Less Than failure check
        assertTrue(
            PriceIndicatorCalculator.evaluateRule(
                stock,
                PriceIndicatorConditionRule(
                    id = "r6",
                    left = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.EQUAL_TO,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1)
                ),
                defaultUseIncomplete = false,
                referenceTimeSec = refAfterAll
            )
        )
        assertFalse(
            PriceIndicatorCalculator.evaluateRule(
                stock,
                PriceIndicatorConditionRule(
                    id = "r7",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.LESS_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1)
                ),
                defaultUseIncomplete = false,
                referenceTimeSec = refAfterAll
            )
        )

        // 7. Insufficient history / missing timeframe candles returns null / false without fabricating dummy values
        val sparseStock = sampleStock("SPARSE", 40_000L, 0.5, 10.0).copy(lastUpdatedMillis = refAfterAll * 1000L)
        assertNull(
            PriceIndicatorCalculator.computeReading(
                sparseStock,
                PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 20),
                useIncompleteCandle = false,
                referenceTimeSec = refAfterAll
            )
        )
        assertFalse(
            PriceIndicatorCalculator.evaluateRule(
                stock.copy(candlesByPriceTimeframe = mapOf(PriceIndicatorTimeframe.D1 to dailyCandles.take(10))),
                PriceIndicatorConditionRule(
                    id = "r8",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 20)
                ),
                defaultUseIncomplete = false,
                referenceTimeSec = refAfterAll
            )
        )

        // 8. ScreenerEvaluator individual AND / OR logic between price indicator rules
        val orConfig = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            priceIndicatorsEnabled = true,
            priceIndicatorRules = listOf(
                PriceIndicatorConditionRule(
                    id = "fail_rule",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.LESS_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1),
                    joinOperator = ConditionLogic.AND
                ),
                PriceIndicatorConditionRule(
                    id = "pass_rule",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 20),
                    joinOperator = ConditionLogic.OR
                )
            )
        )
        assertEquals(listOf("PROMPTEX"), ScreenerEvaluator.filterAndSort(listOf(stock, sparseStock), ScreenerCriteria(conditionConfig = orConfig)).map { it.metadata.ticker })
        val andConfig = orConfig.copy(
            priceIndicatorRules = listOf(
                orConfig.priceIndicatorRules[0],
                orConfig.priceIndicatorRules[1].copy(joinOperator = ConditionLogic.AND)
            )
        )
        assertTrue(ScreenerEvaluator.filterAndSort(listOf(stock, sparseStock), ScreenerCriteria(conditionConfig = andConfig)).isEmpty())
    }

    @Test
    fun `compact candle codec, istYearMonthIndex, domain memoization, and on-demand 7-tf evaluation preserve exact results`() = kotlinx.coroutines.runBlocking {
        // 1. Verify allocation-free istYearMonthIndex matches Calendar(GMT+05:30) across boundaries & leap years
        val istTz = java.util.TimeZone.getTimeZone("GMT+05:30")
        val checkDates = listOf(
            istEpochSec(2020, 2, 29, 23, 59),
            istEpochSec(2024, 1, 1, 0, 5),
            istEpochSec(2025, 12, 31, 23, 55),
            istEpochSec(2026, 3, 1, 0, 0),
            istEpochSec(2026, 11, 16, 14, 30)
        )
        for (ts in checkDates) {
            val cal = java.util.Calendar.getInstance(istTz).apply { timeInMillis = ts * 1000L }
            val expectedYm = cal.get(java.util.Calendar.YEAR) * 12 + cal.get(java.util.Calendar.MONTH)
            assertEquals("IST YearMonth parity failed for ts=$ts", expectedYm, TechnicalIndicators.istYearMonthIndex(ts))
        }

        // 2. Verify zero-alloc decodeCandles & rounded encodeCompactCandles round-trip
        val refSec = istEpochSec(2026, 11, 13, 15, 35)
        val bars5m = (0 until 24).map { idx ->
            val ts = istEpochSec(2026, 11, 13, 9, 15) + idx * 300L
            OhlcCandle(ts, 100.1234 + idx, 102.5678 + idx, 99.4321 + idx, 101.555 + idx, 10_000L + idx * 100L)
        }
        val barsDaily = (0 until 65).map { idx ->
            val month = if (idx < 30) 9 else if (idx < 50) 10 else 11
            val day = if (idx < 30) 1 + idx else if (idx < 50) 1 + (idx - 30) else 1 + (idx - 50)
            val base = 100.0 + idx * 1.5
            OhlcCandle(istEpochSec(2026, month, day, 9, 15), base, base + 4.0, base - 3.0, base + 2.0, 50_000L + idx * 500L)
        }

        val stocksFlow = kotlinx.coroutines.flow.MutableStateFlow<List<StockSnapshotEntity>>(emptyList())
        val dummyDao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = stocksFlow
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = stocksFlow.value
            override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> = flowOf(null)
            override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {}
            override suspend fun upsertStock(item: StockSnapshotEntity) {}
            override suspend fun clearAllStocks() {}
            override fun observeAllIndices() = flowOf(emptyList<com.example.data.local.IndexSnapshotEntity>())
            override suspend fun getStocksBySymbols(symbols: List<String>): List<com.example.data.local.StockSnapshotEntity> = emptyList()
            override suspend fun updatePerf3y(symbol: String, perf3y: Double) {}
            override suspend fun clearAllCandleBlobs() {}
            override suspend fun upsertIndices(items: List<com.example.data.local.IndexSnapshotEntity>) {}
        }
        val repo = MarketRepository(NetworkModule.yahooFinanceApi, dummyDao)
        val compact = repo.encodeCompactCandles(bars5m)
        val decoded = repo.decodeCandles(" $compact ")
        assertEquals(bars5m.size, decoded.size)
        assertEquals(100.12, decoded[0].open, 1e-6)
        assertEquals(102.57, decoded[0].high, 1e-6)
        assertEquals(101.56, decoded[0].close, 1e-6)

        // Also test scientific notation fallback inside decodeCandles
        val sci = repo.decodeCandles("1700000000,1e2,1.05e2,99.5,101.0,5000")
        assertEquals(1, sci.size)
        assertEquals(100.0, sci[0].open, 1e-6)
        assertEquals(105.0, sci[0].high, 1e-6)

        // 3. Verify MarketRepository memoizes unchanged entities and derives all 7 timeframes on demand from M5 + D1
        val e1 = StockSnapshotEntity(
            symbol = "MEMO1.NS",
            lastPrice = barsDaily.last().close,
            previousClose = barsDaily[barsDaily.lastIndex - 1].close,
            openPrice = barsDaily.last().open,
            dayHigh = barsDaily.last().high,
            dayLow = barsDaily.last().low,
            week52High = 250.0,
            week52Low = 80.0,
            volume = 90_000L,
            weekAvgVolume = 60_000L,
            candlesJson = "[]",
            lastUpdatedMillis = refSec * 1000L,
            intradayCandlesJson = repo.encodeCompactCandles(bars5m),
            dailyCandlesJson = repo.encodeCompactCandles(barsDaily),
            dailySyncedMillis = refSec * 1000L,
            ticker = "MEMO1",
            companyName = "Memo One Ltd",
            exchange = "NSE",
            sector = "IT",
            marketCapCr = 50_000L
        )
        val e2 = e1.copy(
            symbol = "MEMO2.NS",
            ticker = "MEMO2",
            intradayCandlesJson = "[]",
            dailyCandlesJson = "[]",
            marketCapCr = 20_000L
        )
        stocksFlow.value = listOf(e1, e2)
        val firstList = repo.observeStocks().first { it.size == 2 }
        assertEquals(2, firstList.size)

        val memo1 = firstList.first { it.metadata.symbol == "MEMO1.NS" }
        // priceCandlesMap only retains base M5 and D1, yet all M5/D1-derived timeframes resolve accurately on demand
        assertEquals(setOf(PriceIndicatorTimeframe.M5, PriceIndicatorTimeframe.D1), memo1.candlesByPriceTimeframe.keys)
        for (tf in PriceIndicatorTimeframe.entries.filter { it != PriceIndicatorTimeframe.M1 }) {
            val tfBars = PriceIndicatorCalculator.candlesForTimeframe(
                stock = memo1,
                timeframe = tf,
                useIncompleteCandle = false,
                referenceTimeSec = refSec
            )
            assertTrue("Expected derived/base candles for $tf", tfBars.isNotEmpty())
        }

        // Update only MEMO2 -> MEMO1 instance is reused via memoization
        val updatedPrice = e2.lastPrice + 1.0
        stocksFlow.value = listOf(e1, e2.copy(lastPrice = updatedPrice))
        val secondList = repo.observeStocks().first { list ->
            list.firstOrNull { it.metadata.symbol == "MEMO2.NS" }?.lastPrice == updatedPrice
        }
        val memo1After = secondList.first { it.metadata.symbol == "MEMO1.NS" }
        assertTrue("Unchanged entity must reuse cached IntradayStock instance", memo1 === memo1After)
    }

    @Test
    fun `price indicator previous Close HL2 HLC3 OHLC4 evaluate 1 day ago and 1 week ago on completed candles`() {
        val refSec = istEpochSec(2026, 11, 13, 12, 0) // Mid-day Nov 13 -> Nov 13 candle is INCOMPLETE!
        // Build real trading-day candles Nov 2..Nov 13:
        // Nov 6 (7 days before Nov 12? Wait: completed last bar = Nov 12, so 1 day ago = Nov 11, 1 week ago = Nov 5!)
        val dailyBars = listOf(
            // Nov 5 (1 week ago relative to Nov 12): Open=100, High=110, Low=90, Close=104 -> HL2=100, HLC3=101.333, OHLC4=101
            OhlcCandle(istEpochSec(2026, 11, 5, 9, 15), 100.0, 110.0, 90.0, 104.0, 10_000L),
            OhlcCandle(istEpochSec(2026, 11, 6, 9, 15), 104.0, 112.0, 100.0, 108.0, 10_000L),
            OhlcCandle(istEpochSec(2026, 11, 9, 9, 15), 108.0, 114.0, 105.0, 110.0, 10_000L),
            OhlcCandle(istEpochSec(2026, 11, 10, 9, 15), 110.0, 116.0, 106.0, 111.0, 10_000L),
            // Nov 11 (1 day ago relative to Nov 12): Open=120, High=130, Low=110, Close=122 -> HL2=120, HLC3=120.667, OHLC4=120.5
            OhlcCandle(istEpochSec(2026, 11, 11, 9, 15), 120.0, 130.0, 110.0, 122.0, 12_000L),
            // Nov 12 (latest COMPLETED daily bar): Close = 121.0 -> > 1W ago (104/100/101.33/101) AND > 1D HL2(120)/HLC3(120.67)/OHLC4(120.5), < 1D Close(122)!
            OhlcCandle(istEpochSec(2026, 11, 12, 9, 15), 119.0, 125.0, 118.0, 121.0, 15_000L),
            // Nov 13 (live INCOMPLETE candle at 12:00 IST): Close = 95.0 (must be ignored when completed-only)
            OhlcCandle(istEpochSec(2026, 11, 13, 9, 15), 121.0, 122.0, 94.0, 95.0, 5_000L)
        )
        val stock = sampleStock("PREVTEST", 40_000L, 2.0, 50.0).copy(
            lastUpdatedMillis = refSec * 1000L,
            candlesByPriceTimeframe = mapOf(PriceIndicatorTimeframe.D1 to dailyBars)
        )

        fun prevRule(id: String, src: PriceIndicatorSource, lb: PriceIndicatorLookback, join: ConditionLogic = ConditionLogic.AND) =
            PriceIndicatorConditionRule(
                id = id,
                left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1, PriceIndicatorLookback.CURRENT),
                operator = PriceComparisonOperator.GREATER_THAN,
                right = PriceIndicatorOperand(src, PriceIndicatorTimeframe.D1, 1, lb),
                joinOperator = join,
                enabled = true
            )

        // 1 day ago (Nov 12 Close=121 vs Nov 11: Close=122, HL2=120, HLC3=120.67, OHLC4=120.5)
        assertFalse(PriceIndicatorCalculator.evaluateRule(stock, prevRule("c1d", PriceIndicatorSource.CLOSE, PriceIndicatorLookback.ONE_DAY_AGO), false, refSec))
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, prevRule("hl2_1d", PriceIndicatorSource.HL2, PriceIndicatorLookback.ONE_DAY_AGO), false, refSec))
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, prevRule("hlc3_1d", PriceIndicatorSource.HLC3, PriceIndicatorLookback.ONE_DAY_AGO), false, refSec))
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, prevRule("ohlc4_1d", PriceIndicatorSource.OHLC4, PriceIndicatorLookback.ONE_DAY_AGO), false, refSec))

        // 1 week ago (Nov 12 Close=121 vs Nov 5: Close=104, HL2=100, HLC3=101.33, OHLC4=101)
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, prevRule("c1w", PriceIndicatorSource.CLOSE, PriceIndicatorLookback.ONE_WEEK_AGO), false, refSec))
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, prevRule("hl2_1w", PriceIndicatorSource.HL2, PriceIndicatorLookback.ONE_WEEK_AGO), false, refSec))
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, prevRule("hlc3_1w", PriceIndicatorSource.HLC3, PriceIndicatorLookback.ONE_WEEK_AGO), false, refSec))
        assertTrue(PriceIndicatorCalculator.evaluateRule(stock, prevRule("ohlc4_1w", PriceIndicatorSource.OHLC4, PriceIndicatorLookback.ONE_WEEK_AGO), false, refSec))

        // Live candle exclusion check: if includeIncomplete = true, Nov 13 Close=95 < all Nov 12 & Nov 6 values -> false
        assertFalse(PriceIndicatorCalculator.evaluateRule(stock, prevRule("live_check", PriceIndicatorSource.HL2, PriceIndicatorLookback.ONE_DAY_AGO), true, refSec))

        // Missing history check: single completed candle cannot satisfy 1 day ago or 1 week ago
        val shortStock = sampleStock("SHORT", 40_000L, 2.0, 50.0).copy(
            lastUpdatedMillis = refSec * 1000L,
            candlesByPriceTimeframe = mapOf(PriceIndicatorTimeframe.D1 to listOf(dailyBars[5]))
        )
        assertFalse(PriceIndicatorCalculator.evaluateRule(shortStock, prevRule("short_1d", PriceIndicatorSource.CLOSE, PriceIndicatorLookback.ONE_DAY_AGO), false, refSec))
        assertFalse(PriceIndicatorCalculator.evaluateRule(shortStock, prevRule("short_1w", PriceIndicatorSource.CLOSE, PriceIndicatorLookback.ONE_WEEK_AGO), false, refSec))

        // Individual AND / OR logic: (Close > Prev Close 1D [false]) OR (Close > Prev OHLC4 1W [true]) -> matches
        val orCfg = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            priceIndicatorsEnabled = true,
            priceIndicatorRules = listOf(
                prevRule("r1", PriceIndicatorSource.CLOSE, PriceIndicatorLookback.ONE_DAY_AGO, ConditionLogic.AND),
                prevRule("r2", PriceIndicatorSource.OHLC4, PriceIndicatorLookback.ONE_WEEK_AGO, ConditionLogic.OR)
            )
        )
        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stock, orCfg))
        val andCfg = orCfg.copy(
            priceIndicatorRules = listOf(orCfg.priceIndicatorRules[0], orCfg.priceIndicatorRules[1].copy(joinOperator = ConditionLogic.AND))
        )
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stock, andCfg))
    }

    @Test
    fun `conditions 7 8 and 9 independently support ANY and At least N match modes`() {
        // Condition 7 (Price > EMA/SMA): close > EMA5 and EMA10, but NOT EMA20 -> 2 of 3 match
        val emas = listOf(115.0, 110.0, 125.0, 130.0, 135.0, 140.0, 145.0)
        val smas = listOf(114.0, 112.0, 126.0, 131.0, 136.0, 141.0, 146.0)
        val maskPartial = MovingAverageBitmask.encode(close = 120.0, emas = emas, smas = smas)
        // Condition 8 (MA Cross): 5>10 (true) and 10>20 (false since 110 < 125) and 20>50 (false since 125 < 130) -> 1 of 3 match
        val stockA = sampleStock("MA_PARTIAL", marketCapCr = 50_000L, changePct = 1.5, volWeekPct = 40.0).copy(
            maSignalsByTimeframe = mapOf(ChartTimeframe.D1 to maskPartial),
            candlesByPriceTimeframe = mapOf(
                PriceIndicatorTimeframe.D1 to listOf(
                    OhlcCandle(istEpochSec(2026, 11, 10, 9, 15), 100.0, 110.0, 90.0, 105.0, 1_000L), // HL2=100, HLC3=101.67, OHLC4=101.25
                    OhlcCandle(istEpochSec(2026, 11, 11, 9, 15), 102.0, 110.0, 96.0, 104.0, 1_000L)  // Close=104 > HL2(103), < 105? Wait: 104 > 103 (true)
                )
            ),
            lastUpdatedMillis = istEpochSec(2026, 11, 12, 16, 0) * 1000L
        )
        // Close=120 > EMA5 only? No, 120 > 115 & 110 (2 of 3). Stock B only has Close > EMA5 (1 of 3).
        val maskOneOnly = MovingAverageBitmask.encode(
            close = 112.0,
            emas = listOf(110.0, 115.0, 125.0, 130.0, 135.0, 140.0, 145.0),
            smas = smas
        )
        val stockB = stockA.copy(
            metadata = stockA.metadata.copy(symbol = "MA_ONE.NS", ticker = "MA_ONE"),
            maSignalsByTimeframe = mapOf(ChartTimeframe.D1 to maskOneOnly)
        )

        // 1. Condition 7 configurable Price/MA with individual AND/OR on real OHLCV candles
        val risingD1 = (0 until 10).map { i ->
            val c = 100.0 + i * 5.0
            OhlcCandle(istEpochSec(2026, 11, 1 + i, 9, 15), c - 1.0, c + 2.0, c - 2.0, c, 10_000L)
        }
        val fallingD1 = (0 until 10).map { i ->
            val c = 200.0 - i * 5.0
            OhlcCandle(istEpochSec(2026, 11, 1 + i, 9, 15), c + 1.0, c + 2.0, c - 2.0, c, 10_000L)
        }
        val stockARising = stockA.copy(candlesByTimeframe = mapOf(ChartTimeframe.D1 to risingD1))
        val stockBFalling = stockB.copy(candlesByTimeframe = mapOf(ChartTimeframe.D1 to fallingD1))

        val c7AndRules = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            priceVsMaEnabled = true,
            priceVsMaRules = listOf(
                PriceVsMaConditionRule(
                    id = "pma_1",
                    timeframe = ChartTimeframe.D1,
                    maType = MovingAverageType.EMA,
                    period = 5,
                    leftOperand = com.example.domain.model.PriceMaOperand.CURRENT_CLOSE,
                    rightOperand = com.example.domain.model.PriceMaOperand.PREVIOUS_MA,
                    joinOperator = ConditionLogic.AND
                ),
                PriceVsMaConditionRule(
                    id = "pma_2",
                    timeframe = ChartTimeframe.D1,
                    maType = MovingAverageType.SMA,
                    period = 3,
                    leftOperand = com.example.domain.model.PriceMaOperand.CURRENT_MA,
                    rightOperand = com.example.domain.model.PriceMaOperand.PREVIOUS_MA,
                    joinOperator = ConditionLogic.AND
                )
            )
        )
        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stockARising, c7AndRules))
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stockBFalling, c7AndRules))

        // Condition 7 multi-rule with OR operator (rule1 fails, rule2 passes -> true)
        val c7OrRules = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            priceVsMaEnabled = true,
            priceVsMaRules = listOf(
                PriceVsMaConditionRule(
                    id = "r1",
                    timeframe = ChartTimeframe.D1,
                    maType = MovingAverageType.EMA,
                    period = 50, // insufficient candles -> false
                    leftOperand = com.example.domain.model.PriceMaOperand.CURRENT_CLOSE,
                    rightOperand = com.example.domain.model.PriceMaOperand.PREVIOUS_MA,
                    joinOperator = ConditionLogic.AND
                ),
                PriceVsMaConditionRule(
                    id = "r2",
                    timeframe = ChartTimeframe.D1,
                    maType = MovingAverageType.SMA,
                    period = 3,
                    leftOperand = com.example.domain.model.PriceMaOperand.CURRENT_CLOSE,
                    rightOperand = com.example.domain.model.PriceMaOperand.PREVIOUS_CLOSE,
                    joinOperator = ConditionLogic.OR
                )
            )
        )
        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stockARising, c7OrRules))
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stockBFalling, c7OrRules))

        // 2. Condition 8 inner pairs ANY vs AT_LEAST_N (2 of 2) & multi-rule maCrossMatchMode = AT_LEAST_N
        val c8InnerAny = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            maCrossEnabled = true,
            maCrossRules = listOf(
                MaCrossConditionRule(
                    id = "mac_1",
                    timeframe = ChartTimeframe.D1,
                    maType = MovingAverageType.EMA,
                    pairs = listOf(MovingAverageCrossPair.P5_GT_10, MovingAverageCrossPair.P10_GT_20),
                    matchMode = com.example.domain.model.ConditionMatchMode.ANY
                )
            )
        )
        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stockA, c8InnerAny))
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stockB, c8InnerAny))

        val c8RulesAtLeast2 = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            maCrossEnabled = true,
            maCrossMatchMode = com.example.domain.model.ConditionMatchMode.AT_LEAST_N,
            maCrossMinMatchCount = 2,
            maCrossRules = listOf(
                MaCrossConditionRule("m1", ChartTimeframe.D1, MovingAverageType.EMA, listOf(MovingAverageCrossPair.P5_GT_10)), // true on stockA
                MaCrossConditionRule("m2", ChartTimeframe.D1, MovingAverageType.EMA, listOf(MovingAverageCrossPair.P10_GT_20)), // false on stockA
                MaCrossConditionRule("m3", ChartTimeframe.D1, MovingAverageType.EMA, listOf(MovingAverageCrossPair.P5_GT_10))  // true on stockA
            )
        )
        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stockA, c8RulesAtLeast2))

        // 3. Condition 9 (Price Indicators) priceIndicatorsMatchMode = AT_LEAST_N (2 of 3)
        val c9AtLeast2 = ScreenerConditionConfig(
            isCustomized = true,
            marketCapEnabled = false,
            priceIndicatorsEnabled = true,
            priceIndicatorsMatchMode = com.example.domain.model.ConditionMatchMode.AT_LEAST_N,
            priceIndicatorsMinMatchCount = 2,
            priceIndicatorRules = listOf(
                PriceIndicatorConditionRule(
                    id = "pi_1",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 1) // 104 > 103 -> true
                ),
                PriceIndicatorConditionRule(
                    id = "pi_2",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.HLC3, PriceIndicatorTimeframe.D1, 1) // 104 > 103.33 -> true
                ),
                PriceIndicatorConditionRule(
                    id = "pi_3",
                    left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                    operator = PriceComparisonOperator.GREATER_THAN,
                    right = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1, PriceIndicatorLookback.ONE_DAY_AGO) // 104 > 105 -> false
                )
            )
        )
        assertTrue(ScreenerEvaluator.evaluateConditionConfig(stockA, c9AtLeast2))
        assertFalse(ScreenerEvaluator.evaluateConditionConfig(stockA, c9AtLeast2.copy(priceIndicatorsMinMatchCount = 3)))
    }
}


