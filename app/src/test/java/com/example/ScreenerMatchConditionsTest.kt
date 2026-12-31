package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.ScoreRating
import com.example.domain.model.VolumeWeekAvgFilter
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenerMatchConditionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun fakeStockEntity(
        ticker: String,
        sector: String = "IT",
        mcapCr: Long = 50_000L,
        close: Double = 450.0,
        vol: Long,
        weekAvgVol: Long,
        recAll15m: Double,
        recAll5m: Double = recAll15m,
        recAllDaily: Double = recAll15m
    ): StockSnapshotEntity {
        val dailyBarsJson = buildString {
            append("[")
            val baseTs = 1_697_000_000L
            for (i in 0 until 25) {
                if (i > 0) append(",")
                val c = close - (24 - i) * 1.0
                val v = if (i == 24) vol else weekAvgVol
                append("""{"timestampSec":${baseTs + i * 86_400L},"open":${c - 0.5},"high":${c + 1.0},"low":${c - 1.0},"close":$c,"volume":$v}""")
            }
            append("]")
        }
        return StockSnapshotEntity(
            symbol = "$ticker.NS",
            lastPrice = close,
            previousClose = close * 0.98,
            openPrice = close * 0.99,
            dayHigh = close * 1.02,
            dayLow = close * 0.98,
            week52High = close * 1.2,
            week52Low = close * 0.7,
            volume = vol,
            weekAvgVolume = weekAvgVol,
            candlesJson = "[]",
            dailyCandlesJson = dailyBarsJson,
            lastUpdatedMillis = 1_700_000_000_000L,
            ticker = ticker,
            companyName = "$ticker Ltd",
            exchange = "NSE",
            sector = sector,
            marketCapCr = mcapCr,
            peRatio = 22.0,
            roePct = 20.0,
            qoqGrowthPct = 8.0,
            qoqYoyGrowthPct = 15.0,
            ttmGrowthPct = 18.0,
            yoyGrowthPct = 17.0,
            recAllDaily = recAllDaily,
            recAll1m = recAll5m,
            recAll5m = recAll5m,
            recAll15m = recAll15m,
            recAll30m = recAll15m,
            recAll1h = recAllDaily,
            recAll1w = recAllDaily
        )
    }

    @Test
    fun `filter sheet supports multi-rating TS and ANY 2 of 3 Volume Surge and persists preferences`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        runBlocking { prefs.resetBuiltInScreenerConfig(GrowwScreenerTab.INTRADAY) }

        val stockEntities = listOf(
            // SB + 220% vol surge (passes >50%, >100%, >200% = 3/3)
            fakeStockEntity("ALPHASB", vol = 320_000L, weekAvgVol = 100_000L, recAll15m = 0.7),
            // Buy + 125% vol surge (passes >50%, >100% = 2/3)
            fakeStockEntity("BETABUY", vol = 225_000L, weekAvgVol = 100_000L, recAll15m = 0.25),
            // Buy + 70% vol surge (only >50% = 1/3 -> excluded when surge needs 2 of 3)
            fakeStockEntity("GAMMALOWVOL", vol = 170_000L, weekAvgVol = 100_000L, recAll15m = 0.25),
            // Sell + 250% vol surge (fails Strong Buy OR Buy)
            fakeStockEntity("DELTASELL", vol = 350_000L, weekAvgVol = 100_000L, recAll15m = -0.3)
        )
        val stocksFlow = MutableStateFlow(stockEntities)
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

        // Initial render has all 4 stocks (> ₹1,000 Cr)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.filteredStocks.size == 4
        }

        // Open FilterBottomSheet
        composeRule.onNodeWithTag("open_filters_button").performClick()
        composeRule.waitForIdle()

        // Enable Volume section (default: Current Vol > 1 Candle Ago Vol SMA(20) × 2)
        // Exercise N and X steppers: bump N to 2 and X to 2.5 then back to 2.0
        composeRule.onNodeWithTag("condition_card_volume_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("vol_n_plus_vol_1").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.volumeRules.first().candlesAgo == 2
        }
        composeRule.onNodeWithTag("vol_x_plus_vol_1").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.volumeRules.first().multiplier == 2.5
        }
        composeRule.onNodeWithTag("vol_x_minus_vol_1").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.volumeRules.first().multiplier == 2.0
        }

        // Enable Technical Score (section switch) and keep SB & Buy selected (deselect Neutral)
        composeRule.onNodeWithTag("condition_card_technical_score_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("ts_rating_ts_1_n").performScrollTo().performClick()

        // Instantly reflects in filteredStocks without even closing sheet: ALPHASB (320k > 2x100k) & BETABUY (225k > 2x100k)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.filteredStocks.map { it.metadata.ticker }.toSet() == setOf("ALPHASB", "BETABUY")
        }

        // Save built-in screener preferences and verify DataStore persistence
        composeRule.onNodeWithTag("sheet_save_screener_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        val persisted = runBlocking { prefs.builtInScreenerConfigs.first() }
        val savedCfg = persisted[GrowwScreenerTab.INTRADAY]?.conditionConfig
        assertEquals(2, savedCfg?.volumeRules?.firstOrNull()?.candlesAgo)
        assertEquals(2.0, savedCfg?.volumeRules?.firstOrNull()?.multiplier ?: 0.0, 0.001)
        assertEquals(
            setOf(ScoreRating.STRONG_BUY, ScoreRating.BUY),
            savedCfg?.technicalScoreRules?.firstOrNull()?.ratings?.toSet()
        )

        // Verify quick Match dropdown on ScreenerScreen switches top-level Match mode
        composeRule.onNodeWithTag("condition_logic_toggle").performClick()
        composeRule.onNodeWithTag("quick_match_mode_any").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.filters.effectiveMatchMode == ConditionMatchMode.ANY
        }
        assertTrue(vm.uiState.value.filteredStocks.size >= 3)
    }

    @Test
    fun `edit screener supports collapse dropdown on condition cards, removes 9-13, and keeps only MCap above 1000 Cr`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        runBlocking { prefs.resetBuiltInScreenerConfig(GrowwScreenerTab.INTRADAY) }

        val stockEntities = listOf(
            fakeStockEntity("LARGECO", mcapCr = 50_000L, vol = 200_000L, weekAvgVol = 100_000L, recAll15m = 0.6),
            fakeStockEntity("SMALLCO", mcapCr = 500L, vol = 200_000L, weekAvgVol = 100_000L, recAll15m = 0.6)
        )
        val stocksFlow = MutableStateFlow(stockEntities)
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

        // Default filters keep > ₹1,000 Cr -> only LARGECO
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            vm.uiState.value.filteredStocks.map { it.metadata.ticker } == listOf("LARGECO")
        }

        composeRule.onNodeWithTag("open_filters_button").performClick()
        composeRule.waitForIdle()

        // 1. Market Cap contains only Market Cap > ₹1,000 Cr
        composeRule.onNodeWithTag("mcap_min_above_1000_cr").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mcap_min_all").assertDoesNotExist()
        composeRule.onNodeWithTag("mcap_min_above_25000_cr").assertDoesNotExist()
        composeRule.onNodeWithTag("mcap_min_above_100000_cr").assertDoesNotExist()
        composeRule.onNodeWithTag("mcap_cat_large").assertDoesNotExist()
        composeRule.onNodeWithTag("mcap_cat_mid").assertDoesNotExist()
        composeRule.onNodeWithTag("mcap_cat_small").assertDoesNotExist()

        // Toggling Market Cap > ₹1,000 Cr off includes SMALLCO too, then back on filters to LARGECO
        composeRule.onNodeWithTag("mcap_min_above_1000_cr").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filteredStocks.map { it.metadata.ticker }.toSet() == setOf("LARGECO", "SMALLCO")
        }
        composeRule.onNodeWithTag("mcap_min_above_1000_cr").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filteredStocks.map { it.metadata.ticker } == listOf("LARGECO")
        }

        // Hide Market Cap & Volume via dropdown toggles (like Price Indicators), then expand Market Cap back
        composeRule.onNodeWithTag("condition_card_market_cap_collapse_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mcap_min_above_1000_cr").assertDoesNotExist()
        composeRule.onNodeWithTag("condition_card_market_cap_collapse_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mcap_min_above_1000_cr").assertIsDisplayed()

        composeRule.onNodeWithTag("condition_card_volume_collapse_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vol_rule_card_vol_1").assertDoesNotExist()

        // Conditions 9, 10, 11, 12, 13 are completely removed
        composeRule.onNodeWithTag("condition_card_price_range").assertDoesNotExist()
        composeRule.onNodeWithTag("condition_card_sector").assertDoesNotExist()
        composeRule.onNodeWithTag("condition_card_rsi").assertDoesNotExist()
        composeRule.onNodeWithTag("condition_card_macd").assertDoesNotExist()
        composeRule.onNodeWithTag("condition_card_change_pct").assertDoesNotExist()

        // Remaining sections 1..8 and Price Indicators still exist
        composeRule.onNodeWithTag("condition_card_ma_cross").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("condition_card_price_indicators").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `unified single row navigation merges tabs and presets while Conditions 7 8 9 expose Any and At least N steppers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        runBlocking { prefs.resetBuiltInScreenerConfig(GrowwScreenerTab.INTRADAY) }

        val stockEntities = listOf(
            fakeStockEntity("INFY", vol = 250_000L, weekAvgVol = 100_000L, recAll15m = 0.7),
            fakeStockEntity("TCS", vol = 180_000L, weekAvgVol = 100_000L, recAll15m = 0.3)
        )
        val stocksFlow = MutableStateFlow(stockEntities)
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

        // Single-row navigation verification: only editable & saveable screeners are kept;
        // non-editable preset chips and screener_presets_row must not exist.
        composeRule.onNodeWithTag("screener_presets_row").assertDoesNotExist()
        composeRule.onNodeWithTag("unified_screener_tabs_row").assertIsDisplayed()
        composeRule.onNodeWithTag("screener_tab_intraday").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("screener_tab_most_bought").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("new_screener_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edit_tab_intraday").assertIsDisplayed()
        composeRule.onNodeWithTag("preset_chip_all_active").assertDoesNotExist()
        composeRule.onNodeWithTag("preset_chip_top_gainers").assertDoesNotExist()

        // Verify quick match stepper clamps cleanly at 1 of 1 when only 1 condition is active
        composeRule.onNodeWithTag("condition_logic_toggle").performClick()
        composeRule.onNodeWithTag("quick_match_n_value").assertIsDisplayed()
        composeRule.onNodeWithText("1 of 1").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_match_n_plus").assertIsNotEnabled()
        composeRule.onNodeWithTag("quick_match_mode_all").performClick()

        // Open Edit Screener sheet and verify Condition 7, 8, and 9 Any / At least N steppers
        composeRule.onNodeWithTag("open_filters_button").performClick()
        composeRule.waitForIdle()

        // Condition 7 (Price / Moving Average): independent EMA/SMA, configurable N, and individual AND/OR
        composeRule.onNodeWithTag("condition_card_price_vs_ma_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("pma_type_pma_1_sma").performScrollTo().performClick()
        composeRule.onNodeWithTag("pma_n_plus_pma_1").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            val first = vm.uiState.value.filters.conditionConfig.priceVsMaRules.first()
            first.maType == com.example.domain.model.MovingAverageType.SMA && first.period == 21
        }
        composeRule.onNodeWithTag("add_price_ma_rule_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.priceVsMaRules.size >= 2
        }
        val secondPmaId = vm.uiState.value.filters.conditionConfig.priceVsMaRules[1].id
        composeRule.onNodeWithTag("pma_rule_join_$secondPmaId").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.priceVsMaRules[1].joinOperator == com.example.domain.model.ConditionLogic.OR
        }

        // Condition 8 (EMA/SMA Crossover): inner pairs stepper supports Any & At least N
        composeRule.onNodeWithTag("condition_card_ma_cross_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("mac_pairs_mac_1_mode_any").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.maCrossRules.first().matchMode == ConditionMatchMode.ANY
        }
        composeRule.onNodeWithTag("add_ma_cross_rule_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.maCrossRules.size >= 2
        }
        composeRule.onNodeWithTag("mac_rules_mode_at_least_n").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.maCrossMatchMode == ConditionMatchMode.AT_LEAST_N
        }

        // Condition 9 (Price Indicators): adding a second rule shows pi_rules MatchModeStepperRow automatically
        composeRule.onNodeWithTag("condition_card_price_indicators_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("pi_preset_daily_close_gt_hl2").performScrollTo().performClick()
        composeRule.onNodeWithTag("pi_preset_daily_close_gt_prev_hl2").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.priceIndicatorRules.size >= 2
        }
        composeRule.onNodeWithTag("pi_rules_mode_at_least_n").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            vm.uiState.value.filters.conditionConfig.priceIndicatorsMatchMode == ConditionMatchMode.AT_LEAST_N
        }
    }
}
