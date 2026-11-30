package com.example

import com.example.data.repository.SwotAnalysisRepository
import com.example.domain.model.AiStockAnalysis
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CorporateAnnouncement
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.NewsSentiment
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PivotLevels
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockMetadata
import com.example.domain.model.StockNewsArticle
import com.example.domain.model.StockSwotAnalysis
import com.example.domain.model.SwotFinding
import com.example.domain.model.SwotUiState
import com.example.domain.model.TechnicalSummary
import com.example.ui.components.HoldingOverallSentiment
import com.example.ui.components.computeWatchlist24hPerformance
import com.example.ui.components.resolveHoldingOverallSentiment
import com.example.ui.viewmodel.AiStockUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortfolioAutoAnalysisAndWatchlistChartTest {

    @Test
    fun `computeWatchlist24hPerformance returns null when watchlist has no valid priced stocks`() {
        assertNull(computeWatchlist24hPerformance(emptyList()))
        val zeroStock = buildStock("INFY.NS", "INFY", lastPrice = 0.0, prevClose = 0.0, candles = emptyList())
        assertNull(computeWatchlist24hPerformance(listOf(zeroStock)))
    }

    @Test
    fun `computeWatchlist24hPerformance aggregates genuine intraday candles and identifies leader and laggard`() {
        val baseTs = 1_764_215_700L
        val stockA = buildStock(
            symbol = "TCS.NS",
            ticker = "TCS",
            lastPrice = 4200.0,
            prevClose = 4000.0,
            candles = listOf(
                OhlcCandle(baseTs, 4010.0, 4060.0, 4000.0, 4050.0, 1000L),
                OhlcCandle(baseTs + 900L, 4050.0, 4150.0, 4040.0, 4120.0, 1200L),
                OhlcCandle(baseTs + 1800L, 4120.0, 4210.0, 4110.0, 4200.0, 1500L)
            )
        )
        val stockB = buildStock(
            symbol = "HDFCBANK.NS",
            ticker = "HDFCBANK",
            lastPrice = 1600.0,
            prevClose = 1700.0,
            candles = listOf(
                OhlcCandle(baseTs, 1690.0, 1700.0, 1650.0, 1660.0, 2000L),
                OhlcCandle(baseTs + 900L, 1660.0, 1670.0, 1620.0, 1630.0, 2100L),
                OhlcCandle(baseTs + 1800L, 1630.0, 1640.0, 1595.0, 1600.0, 2400L)
            )
        )

        val perf = computeWatchlist24hPerformance(listOf(stockA, stockB))
        assertNotNull(perf)
        perf!!

        assertEquals(2, perf.stockCount)
        assertEquals(5800.0, perf.currentTotalValue, 0.01)
        assertEquals(5700.0, perf.baselineValue, 0.01)
        assertEquals(100.0, perf.changeAmount, 0.01)
        assertEquals((100.0 / 5700.0) * 100.0, perf.changePercent, 0.01)
        assertTrue(perf.points.size >= 3)
        assertEquals(5800.0, perf.points.last().totalValue, 0.01)
        assertEquals("TCS", perf.topGainerTicker)
        assertEquals("HDFCBANK", perf.topLoserTicker)
    }

    @Test
    fun `SwotAnalysisRepository fingerprint detects meaningful news, corporate actions, and TS band changes`() {
        val baseStock = buildStock("INFY.NS", "INFY", lastPrice = 1500.0, prevClose = 1480.0, technicalScore = 58, technicalRating = ScoreRating.NEUTRAL)
        val fpBase = SwotAnalysisRepository.computeFinancialFingerprint(
            canonicalKey = "INFY",
            stock = baseStock,
            deepData = null,
            announcements = emptyList(),
            newsSummary = null
        )

        // Identical inputs produce identical fingerprint
        val fpSame = SwotAnalysisRepository.computeFinancialFingerprint(
            canonicalKey = "INFY",
            stock = baseStock.copy(lastPrice = 1505.0),
            deepData = null,
            announcements = emptyList(),
            newsSummary = null
        )
        assertEquals(fpBase, fpSame)

        // New verified news headline triggers fingerprint change
        val news = NewsSentimentSummary(
            overallSentiment = NewsSentiment.BULLISH,
            overallScore = 65,
            bullishCount = 1,
            articles = listOf(
                StockNewsArticle(
                    id = "news_1",
                    title = "Infosys wins $2B multi-year cloud transformation deal",
                    publisher = "Economic Times",
                    link = "https://example.com/news/1",
                    publishedAtSec = 1_764_220_000L,
                    sentiment = NewsSentiment.BULLISH,
                    sentimentScore = 70
                )
            )
        )
        val fpWithNews = SwotAnalysisRepository.computeFinancialFingerprint(
            canonicalKey = "INFY",
            stock = baseStock,
            deepData = null,
            announcements = emptyList(),
            newsSummary = news
        )
        assertNotEquals(fpBase, fpWithNews)

        // New corporate announcement triggers fingerprint change
        val fpWithAnnouncement = SwotAnalysisRepository.computeFinancialFingerprint(
            canonicalKey = "INFY",
            stock = baseStock,
            deepData = null,
            announcements = listOf(CorporateAnnouncement("Board approves interim dividend", "Dividend", "20-Nov-2026", "NSE")),
            newsSummary = null
        )
        assertNotEquals(fpBase, fpWithAnnouncement)

        // Meaningful TS rating/band upgrade triggers fingerprint change
        val upgradedStock = buildStock("INFY.NS", "INFY", lastPrice = 1550.0, prevClose = 1480.0, technicalScore = 82, technicalRating = ScoreRating.STRONG_BUY)
        val fpUpgradedTs = SwotAnalysisRepository.computeFinancialFingerprint(
            canonicalKey = "INFY",
            stock = upgradedStock,
            deepData = null,
            announcements = emptyList(),
            newsSummary = null
        )
        assertNotEquals(fpBase, fpUpgradedTs)
    }

    @Test
    fun `resolveHoldingOverallSentiment resolves Bullish, Neutral, and Bearish accurately`() {
        val stockNeutral = buildStock("SBIN.NS", "SBIN", lastPrice = 820.0, prevClose = 815.0, technicalScore = 52, fundamentalScore = 54)

        val bullishAi = AiStockUiState.Success(
            AiStockAnalysis(
                symbol = "SBIN.NS",
                stance = "Bullish",
                headline = "Strong momentum across timeframes",
                technicalSummary = "RSI and MACD aligned upward",
                timeframeHighlights = listOf("Daily Buy"),
                fundamentalSummary = "Steady ROE and earnings growth",
                growthDrivers = listOf("Retail credit growth"),
                keyRisks = listOf("Margin normalization"),
                actionPlan = "Hold above support",
                generatedAtMillis = 1_764_220_000L
            )
        )
        val bearishSwot = SwotUiState.Success(
            analysis = StockSwotAnalysis(
                canonicalKey = "SBIN",
                symbol = "SBIN.NS",
                ticker = "SBIN",
                companyName = "SBI",
                exchange = "NSE",
                overallStance = "Bearish",
                executiveSummary = "Margin pressure",
                strengths = listOf(SwotFinding("Deposit franchise", "Large CASA base")),
                weaknesses = listOf(SwotFinding("NIM pressure", "Higher funding costs")),
                opportunities = listOf(SwotFinding("Credit growth", "Retail lending")),
                threats = listOf(SwotFinding("Rate cycle", "Policy shifts")),
                sourceReferences = listOf("NSE Exchange"),
                dataFingerprint = "fp_sbin",
                analyzedAtMillis = 1_764_220_000L
            ),
            isFromCache = false
        )

        assertEquals(
            HoldingOverallSentiment.BULLISH,
            resolveHoldingOverallSentiment(bullishAi, SwotUiState.Idle, stockNeutral)
        )
        assertEquals(
            HoldingOverallSentiment.BEARISH,
            resolveHoldingOverallSentiment(AiStockUiState.Idle, bearishSwot, stockNeutral)
        )
        // Bullish (+1) + Bearish (-1) balances to Neutral
        assertEquals(
            HoldingOverallSentiment.NEUTRAL,
            resolveHoldingOverallSentiment(bullishAi, bearishSwot, stockNeutral)
        )
    }

    private fun buildStock(
        symbol: String,
        ticker: String,
        lastPrice: Double,
        prevClose: Double,
        candles: List<OhlcCandle> = emptyList(),
        technicalScore: Int = 65,
        technicalRating: ScoreRating = ScoreRating.BUY,
        fundamentalScore: Int = 72
    ): IntradayStock {
        val change = lastPrice - prevClose
        val changePct = if (prevClose > 0.0) (change / prevClose) * 100.0 else 0.0
        val metrics = FundamentalMetrics(
            qoqGrowthPct = 10.0,
            qoqYoyGrowthPct = 14.0,
            ttmGrowthPct = 18.0,
            yoyGrowthPct = 16.0,
            peRatio = 26.0,
            roePct = 22.0,
            debtToEquity = 0.1,
            operatingMarginPct = 21.0,
            netMarginPct = 16.0
        )
        val tech = TechnicalSummary(
            rsi14 = 58.0,
            macdLine = 1.2,
            macdSignal = 0.8,
            macdHistogram = 0.4,
            isMacdBullish = true,
            vwap = prevClose,
            vwapSeries = listOf(prevClose),
            ema20Series = listOf(prevClose),
            ema50Series = listOf(prevClose),
            volumeRatio = 1.5,
            pivots = PivotLevels(prevClose, prevClose * 1.02, prevClose * 1.04, prevClose * 0.98, prevClose * 0.96),
            primarySignal = IntradaySignal.VWAP_BREAKOUT,
            technicalScore = technicalScore,
            technicalRating = technicalRating
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = symbol,
                ticker = ticker,
                companyName = "$ticker Ltd",
                sector = "IT",
                marketCapCategory = MarketCapCategory.LARGE,
                marketCapCr = 250_000L,
                fundamentals = metrics,
                exchange = "NSE"
            ),
            lastPrice = lastPrice,
            previousClose = prevClose,
            openPrice = prevClose,
            dayHigh = maxOf(lastPrice, prevClose),
            dayLow = minOf(lastPrice, prevClose),
            week52High = lastPrice * 1.1,
            week52Low = lastPrice * 0.75,
            volume = 1_500_000L,
            weekAvgVolume = 1_000_000L,
            volumeVsWeekAvgPercent = 50.0,
            downFrom52WHighPercent = 9.1,
            upFrom52WLowPercent = 33.3,
            change = change,
            changePercent = changePct,
            candles = candles,
            technicals = tech,
            fundamentalSummary = FundamentalSummary(
                metrics = metrics,
                fundamentalScore = fundamentalScore,
                fundamentalRating = if (fundamentalScore >= 70) ScoreRating.STRONG_BUY else ScoreRating.NEUTRAL
            ),
            lastUpdatedMillis = 1_764_220_000_000L,
            candlesByTimeframe = if (candles.isNotEmpty()) mapOf(ChartTimeframe.M15 to candles) else emptyMap()
        )
    }
}
