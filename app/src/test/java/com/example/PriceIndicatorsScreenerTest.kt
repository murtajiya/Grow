package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.IndexSnapshotEntity
import com.example.data.local.StockSnapshotDao
import com.example.data.local.StockSnapshotEntity
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.NetworkModule
import com.example.data.repository.MarketRepository
import com.example.domain.model.ConditionLogic
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceIndicatorLookback
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.ui.screens.ScreenerScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.ScreenerViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PriceIndicatorsScreenerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun istSec(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("GMT+05:30"))
        cal.set(year, month - 1, day, hour, minute, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis / 1000L
    }

    private fun encodeCompact(candles: List<OhlcCandle>): String {
        return candles.joinToString(";") { c ->
            "${c.timestampSec},${c.open},${c.high},${c.low},${c.close},${c.volume}"
        }
    }

    private fun fakeStock(
        ticker: String,
        intradayCandles: List<OhlcCandle>,
        dailyCandles: List<OhlcCandle>,
        refTimeMillis: Long
    ): StockSnapshotEntity {
        val lastBar = dailyCandles.lastOrNull()
        val close = lastBar?.close ?: 200.0
        return StockSnapshotEntity(
            symbol = "$ticker.NS",
            lastPrice = close,
            previousClose = close * 0.99,
            openPrice = lastBar?.open ?: (close * 0.995),
            dayHigh = lastBar?.high ?: (close * 1.02),
            dayLow = lastBar?.low ?: (close * 0.98),
            week52High = close * 1.25,
            week52Low = close * 0.75,
            volume = 250_000L,
            weekAvgVolume = 100_000L,
            candlesJson = "[]",
            lastUpdatedMillis = refTimeMillis,
            intradayCandlesJson = encodeCompact(intradayCandles),
            dailyCandlesJson = encodeCompact(dailyCandles),
            dailySyncedMillis = refTimeMillis,
            ticker = ticker,
            companyName = "$ticker Ltd",
            exchange = "NSE",
            sector = "IT",
            marketCapCr = 50_000L,
            peRatio = 20.0,
            roePct = 18.0,
            qoqGrowthPct = 10.0,
            qoqYoyGrowthPct = 15.0,
            ttmGrowthPct = 16.0,
            yoyGrowthPct = 14.0,
            recAllDaily = 0.4,
            recAll1m = 0.3,
            recAll5m = 0.35,
            recAll15m = 0.4,
            recAll30m = 0.4,
            recAll1h = 0.4,
            recAll1w = 0.4
        )
    }

    @Test
    fun `collapsible Price Indicators filters multi-timeframe OHLC conditions live and persists`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        runBlocking { prefs.resetBuiltInScreenerConfig(GrowwScreenerTab.INTRADAY) }

        val refSec = istSec(2026, 11, 13, 15, 35)
        val refMillis = refSec * 1000L

        // Strong BULLISH stock:
        // - 15m (from 5m): HL2 = (120 + 100)/2 = 110 > OHLC4 = (100+120+100+104)/4 = 106
        val bull5m = listOf(
            OhlcCandle(istSec(2026, 11, 13, 11, 0), 100.0, 115.0, 100.0, 102.0, 1_000L),
            OhlcCandle(istSec(2026, 11, 13, 11, 5), 102.0, 120.0, 101.0, 103.0, 1_000L),
            OhlcCandle(istSec(2026, 11, 13, 11, 10), 103.0, 112.0, 100.0, 104.0, 1_000L)
        )
        // - Daily: 24 prior days + today (Nov 13) Close = 220 > Daily HL2 = 202.5 AND > 20p HL2
        val bullDaily = (0 until 25).map { idx ->
            val day = 1 + idx
            val base = 100.0 + idx * 2.0
            if (idx == 24) {
                OhlcCandle(istSec(2026, 11, 13, 9, 15), 185.0, 225.0, 180.0, 220.0, 5_000L)
            } else {
                OhlcCandle(istSec(2026, 10, day, 9, 15), base, base + 4.0, base - 4.0, base + 1.0, 4_000L)
            }
        }

        // Bearish / non-matching stock:
        // - 15m (from 5m): HL2 = (110 + 90)/2 = 100 < OHLC4 = (108+110+90+108)/4 = 104
        val bear5m = listOf(
            OhlcCandle(istSec(2026, 11, 13, 11, 0), 108.0, 110.0, 95.0, 102.0, 1_000L),
            OhlcCandle(istSec(2026, 11, 13, 11, 5), 102.0, 109.0, 90.0, 105.0, 1_000L),
            OhlcCandle(istSec(2026, 11, 13, 11, 10), 105.0, 108.0, 98.0, 108.0, 1_000L)
        )
        val bearDaily = (0 until 25).map { idx ->
            val day = 1 + idx
            if (idx == 24) {
                OhlcCandle(istSec(2026, 11, 13, 9, 15), 200.0, 205.0, 190.0, 192.0, 4_000L)
            } else {
                OhlcCandle(istSec(2026, 10, day, 9, 15), 200.0, 205.0, 190.0, 192.0, 4_000L)
            }
        }

        val stocksFlow = MutableStateFlow(
            listOf(
                fakeStock("BULLIND", bull5m, bullDaily, refMillis),
                fakeStock("BEARIND", bear5m, bearDaily, refMillis)
            )
        )
        val dao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = stocksFlow
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = stocksFlow.value
            override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> =
                flowOf(stocksFlow.value.firstOrNull { it.symbol == symbol })
            override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {}
            override suspend fun upsertStock(item: StockSnapshotEntity) {}
            override suspend fun clearAllStocks() {}
            override fun observeAllIndices(): Flow<List<IndexSnapshotEntity>> = flowOf(emptyList())
            override suspend fun getStocksBySymbols(symbols: List<String>): List<StockSnapshotEntity> = emptyList()
            override suspend fun updatePerf3y(symbol: String, perf3y: Double) {}
            override suspend fun clearAllCandleBlobs() {}
            override suspend fun upsertIndices(items: List<IndexSnapshotEntity>) {}
        }
        val marketRepo = MarketRepository(NetworkModule.yahooFinanceApi, dao)
        val vm = ScreenerViewModel(marketRepo, prefs)

        composeRule.setContent {
            val state by vm.uiState.collectAsStateWithLifecycle()
            IntradayPulseTheme(darkTheme = true) {
                ScreenerScreen(
                    uiState = state,
                    isDarkTheme = true,
                    onToggleTheme = {},
                    onRefresh = {},
                    onToggleAutoLive = {},
                    onClearActionFeedback = vm::clearActionFeedback,
                    onSetViewMode = vm::setViewMode,
                    onSelectTimeframe = vm::selectTimeframe,
                    onToggleConditionLogic = vm::toggleConditionLogic,
                    onSelectConditionLogic = vm::setConditionLogic,
                    onToggleMin1000Cr = vm::toggleMin1000Cr,
                    onSelectMarketCapMin = vm::updateMarketCapMin,
                    onQueryChange = vm::updateQuery,
                    onTogglePreset = vm::togglePreset,
                    onToggleCap = vm::toggleCap,
                    onToggleSector = vm::toggleSector,
                    onToggleRsi = vm::toggleRsiZone,
                    onToggleMacd = vm::toggleMacdFilter,
                    onToggleChange = vm::toggleChangeFilter,
                    onToggleVolWeekAvg = vm::toggleVolWeekAvgFilter,
                    onToggle52WHigh = vm::toggleWeek52HighFilter,
                    onToggle52WLow = vm::toggleWeek52LowFilter,
                    onToggleTsRating = vm::toggleTsRating,
                    onToggleFsRating = vm::toggleFsRating,
                    onSelectSort = vm::updateSortOption,
                    onClearFilters = vm::clearAdvancedFilters,
                    onResetConditionConfig = vm::resetConditionConfig,
                    onUpdateConditionConfig = vm::updateConditionConfig,
                    onSelectScreenerTab = vm::selectScreenerTab,
                    onSaveActiveScreener = vm::saveActiveScreener,
                    onSaveAsNewScreener = vm::saveAsNewScreener,
                    onApplySavedScreener = vm::applySavedScreener,
                    onDeleteSavedScreener = vm::deleteSavedScreener,
                    onToggleWatchlist = vm::toggleWatchlist,
                    onStockClick = {},
                    onSelectMatchMode = vm::setConditionMatchMode,
                    onSetMinMatchCount = vm::setMinMatchCount
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.filteredStocks.size == 2
        }

        // Open Edit Screener bottom sheet
        composeRule.onNodeWithTag("open_filters_button").performClick()
        composeRule.waitForIdle()

        // Collapsible "Price Indicators" section is collapsed initially when disabled
        composeRule.onNodeWithTag("condition_card_price_indicators").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("price_indicators_collapse_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Tap 15m HL2 > 15m OHLC4 preset (replaces untouched default), then append Daily Close > 20p HL2 preset
        composeRule.onNodeWithTag("pi_preset_15m_hl2_gt_ohlc4").performScrollTo().performClick()
        composeRule.onNodeWithTag("pi_preset_daily_close_gt_20p_hl2").performScrollTo().performClick()

        // Exercise completed vs incomplete candle toggle
        composeRule.onNodeWithTag("price_indicators_include_incomplete").performScrollTo().performClick()
        composeRule.onNodeWithTag("price_indicators_completed_only").performScrollTo().performClick()

        // Filtered stocks update live to only BULLIND
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.filteredStocks.map { it.metadata.ticker } == listOf("BULLIND")
        }

        // Save screener and verify DataStore persistence
        composeRule.onNodeWithTag("sheet_save_screener_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        val savedCfg = runBlocking { prefs.builtInScreenerConfigs.first() }[GrowwScreenerTab.INTRADAY]?.conditionConfig
        assertTrue(savedCfg?.priceIndicatorsEnabled == true)
        assertEquals(false, savedCfg?.priceIndicatorsIncludeIncomplete)
        assertEquals(2, savedCfg?.priceIndicatorRules?.size)
        assertEquals(PriceIndicatorTimeframe.M15, savedCfg?.priceIndicatorRules?.get(0)?.left?.timeframe)
        assertEquals(PriceIndicatorSource.OHLC4, savedCfg?.priceIndicatorRules?.get(0)?.right?.source)
        assertEquals(20, savedCfg?.priceIndicatorRules?.get(1)?.right?.period)
    }

    @Test
    fun `price indicators support Previous Close HL2 HLC3 OHLC4 with independent 1 day ago or 1 week ago and individual AND OR logic`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        runBlocking { prefs.resetBuiltInScreenerConfig(GrowwScreenerTab.INTRADAY) }

        val refSec = istSec(2026, 11, 13, 15, 35)
        val refMillis = refSec * 1000L

        // Stock A ("DAYONLY"): Daily Close (Nov 13 = 105) > 1D ago Close (Nov 12 = 102), but <= 1W ago HL2 (Nov 6 = 110)
        val dayOnlyDaily = listOf(
            OhlcCandle(istSec(2026, 11, 6, 9, 15), 108.0, 115.0, 105.0, 112.0, 10_000L), // 1W ago HL2=110, Close=112
            OhlcCandle(istEpochSecOrIst(2026, 11, 11), 100.0, 104.0, 99.0, 101.0, 10_000L),
            OhlcCandle(istSec(2026, 11, 12, 9, 15), 100.0, 104.0, 98.0, 102.0, 10_000L), // 1D ago Close=102, HL2=101
            OhlcCandle(istSec(2026, 11, 13, 9, 15), 102.0, 106.0, 101.0, 105.0, 12_000L)  // Current Close=105
        )
        // Stock B ("WEEKONLY"): Daily Close (Nov 13 = 105) <= 1D ago Close (Nov 12 = 108), but > 1W ago HL2 (Nov 6 = 95)
        val weekOnlyDaily = listOf(
            OhlcCandle(istSec(2026, 11, 6, 9, 15), 94.0, 100.0, 90.0, 96.0, 10_000L),   // 1W ago HL2=95
            OhlcCandle(istSec(2026, 11, 11, 9, 15), 105.0, 110.0, 103.0, 106.0, 10_000L),
            OhlcCandle(istSec(2026, 11, 12, 9, 15), 107.0, 112.0, 104.0, 108.0, 10_000L), // 1D ago Close=108
            OhlcCandle(istSec(2026, 11, 13, 9, 15), 106.0, 107.0, 103.0, 105.0, 12_000L)  // Current Close=105
        )

        val stocksFlow = MutableStateFlow(
            listOf(
                fakeStock("DAYONLY", emptyList(), dayOnlyDaily, refMillis),
                fakeStock("WEEKONLY", emptyList(), weekOnlyDaily, refMillis)
            )
        )
        val dao = object : StockSnapshotDao {
            override fun observeAllStocks(): Flow<List<StockSnapshotEntity>> = stocksFlow
            override suspend fun getAllStocksOnce(): List<StockSnapshotEntity> = stocksFlow.value
            override fun observeStock(symbol: String): Flow<StockSnapshotEntity?> =
                flowOf(stocksFlow.value.firstOrNull { it.symbol == symbol })
            override suspend fun upsertStocks(items: List<StockSnapshotEntity>) {}
            override suspend fun upsertStock(item: StockSnapshotEntity) {}
            override suspend fun clearAllStocks() {}
            override fun observeAllIndices(): Flow<List<IndexSnapshotEntity>> = flowOf(emptyList())
            override suspend fun getStocksBySymbols(symbols: List<String>): List<StockSnapshotEntity> = emptyList()
            override suspend fun updatePerf3y(symbol: String, perf3y: Double) {}
            override suspend fun clearAllCandleBlobs() {}
            override suspend fun upsertIndices(items: List<IndexSnapshotEntity>) {}
        }
        val marketRepo = MarketRepository(NetworkModule.yahooFinanceApi, dao)
        val vm = ScreenerViewModel(marketRepo, prefs)

        composeRule.setContent {
            val state by vm.uiState.collectAsStateWithLifecycle()
            IntradayPulseTheme(darkTheme = true) {
                ScreenerScreen(
                    uiState = state,
                    isDarkTheme = true,
                    onToggleTheme = {},
                    onRefresh = {},
                    onToggleAutoLive = {},
                    onClearActionFeedback = vm::clearActionFeedback,
                    onSetViewMode = vm::setViewMode,
                    onSelectTimeframe = vm::selectTimeframe,
                    onToggleConditionLogic = vm::toggleConditionLogic,
                    onSelectConditionLogic = vm::setConditionLogic,
                    onToggleMin1000Cr = vm::toggleMin1000Cr,
                    onSelectMarketCapMin = vm::updateMarketCapMin,
                    onQueryChange = vm::updateQuery,
                    onTogglePreset = vm::togglePreset,
                    onToggleCap = vm::toggleCap,
                    onToggleSector = vm::toggleSector,
                    onToggleRsi = vm::toggleRsiZone,
                    onToggleMacd = vm::toggleMacdFilter,
                    onToggleChange = vm::toggleChangeFilter,
                    onToggleVolWeekAvg = vm::toggleVolWeekAvgFilter,
                    onToggle52WHigh = vm::toggleWeek52HighFilter,
                    onToggle52WLow = vm::toggleWeek52LowFilter,
                    onToggleTsRating = vm::toggleTsRating,
                    onToggleFsRating = vm::toggleFsRating,
                    onSelectSort = vm::updateSortOption,
                    onClearFilters = vm::clearAdvancedFilters,
                    onResetConditionConfig = vm::resetConditionConfig,
                    onUpdateConditionConfig = vm::updateConditionConfig,
                    onSelectScreenerTab = vm::selectScreenerTab,
                    onSaveActiveScreener = vm::saveActiveScreener,
                    onSaveAsNewScreener = vm::saveAsNewScreener,
                    onApplySavedScreener = vm::applySavedScreener,
                    onDeleteSavedScreener = vm::deleteSavedScreener,
                    onToggleWatchlist = vm::toggleWatchlist,
                    onStockClick = {},
                    onSelectMatchMode = vm::setConditionMatchMode,
                    onSetMinMatchCount = vm::setMinMatchCount
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) { vm.uiState.value.filteredStocks.size == 2 }

        composeRule.onNodeWithTag("open_filters_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("price_indicators_collapse_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Verify all 4 previous-period comparison presets exist and add two rules:
        // pi_1: D Close > Prev Close (1 day ago)
        // pi_2: D Close > Prev HL2 (switched independently to 1 week ago)
        composeRule.onNodeWithTag("pi_preset_daily_close_gt_prev_ohlc4").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pi_preset_daily_close_gt_prev_hlc3").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pi_preset_daily_close_gt_prev_close").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.filters.conditionConfig.priceIndicatorsEnabled &&
                vm.uiState.value.filters.conditionConfig.priceIndicatorRules.any { it.id == "pi_1" }
        }
        composeRule.onNodeWithTag("pi_preset_daily_close_gt_prev_hl2").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.filters.conditionConfig.priceIndicatorRules.any { it.id == "pi_2" }
        }
        composeRule.waitForIdle()

        // Switch ONLY pi_2 independently to 1 week ago
        composeRule.onNodeWithTag("pi_lookback_pi_2_1w").performScrollTo().performClick()
        composeRule.waitForIdle()

        // With AND between pi_1 (1D ago Close) and pi_2 (1W ago HL2), neither stock satisfies both -> empty
        composeRule.waitUntil(timeoutMillis = 8_000L) {
            vm.uiState.value.filteredStocks.isEmpty()
        }

        // Toggle pi_2's individual connector from AND -> OR -> both DAYONLY and WEEKONLY pass!
        composeRule.onNodeWithTag("pi_rule_join_pi_2").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 8_000L) {
            vm.uiState.value.filteredStocks.map { it.metadata.ticker }.toSet() == setOf("DAYONLY", "WEEKONLY")
        }

        // Save and verify persistence of independent lookbacks + OR join
        composeRule.onNodeWithTag("sheet_save_screener_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        val savedCfg = runBlocking { prefs.builtInScreenerConfigs.first() }[GrowwScreenerTab.INTRADAY]?.conditionConfig
        assertEquals(PriceIndicatorLookback.ONE_DAY_AGO, savedCfg?.priceIndicatorRules?.get(0)?.right?.lookback)
        assertEquals(PriceIndicatorLookback.ONE_WEEK_AGO, savedCfg?.priceIndicatorRules?.get(1)?.right?.lookback)
        assertEquals(ConditionLogic.OR, savedCfg?.priceIndicatorRules?.get(1)?.joinOperator)
    }

    private fun istEpochSecOrIst(year: Int, month: Int, day: Int): Long = istSec(year, month, day, 9, 15)
}
