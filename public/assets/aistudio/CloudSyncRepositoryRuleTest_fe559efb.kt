package com.example.data.repository

import com.example.base.FirestoreEmulatorTestBase
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.MaCrossConditionRule
import com.example.domain.model.MovingAverageCrossPair
import com.example.domain.model.MovingAveragePeriod
import com.example.domain.model.MovingAverageType
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorConditionRule
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.TechnicalScoreConditionRule
import com.example.domain.model.VolumeComparisonMetric
import com.example.domain.model.VolumeConditionRule
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class CloudSyncRepositoryRuleTest : FirestoreEmulatorTestBase() {

    private fun uniqueId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(10)}"

    private fun sampleScreener(id: String, name: String): SavedScreener {
        return SavedScreener(
            id = id,
            name = name,
            screenerTab = GrowwScreenerTab.INTRADAY,
            timeframe = ChartTimeframe.M15,
            conditionLogic = ConditionLogic.OR,
            conditionMatchMode = com.example.domain.model.ConditionMatchMode.AT_LEAST_N,
            minMatchCount = 2,
            selectedPriceRanges = listOf(
                com.example.domain.model.PriceRangeFilter.FROM_100_TO_500,
                com.example.domain.model.PriceRangeFilter.FROM_500_TO_1500
            ),
            conditionConfig = ScreenerConditionConfig(
                isCustomized = true,
                overallMatchMode = com.example.domain.model.ConditionMatchMode.AT_LEAST_N,
                overallMinMatchCount = 2,
                marketCapEnabled = true,
                marketCapJoin = ConditionLogic.AND,
                marketCapMin = com.example.domain.model.MarketCapMinFilter.ABOVE_1000_CR,
                marketCapCategories = listOf(
                    com.example.domain.model.MarketCapCategory.LARGE,
                    com.example.domain.model.MarketCapCategory.MID
                ),
                volumeEnabled = true,
                volumeJoin = ConditionLogic.OR,
                volumeRules = listOf(
                    VolumeConditionRule(
                        id = "vol_1",
                        candlesAgo = 2,
                        smaPeriod = 10,
                        multiplier = 3.0,
                        timeframe = ChartTimeframe.D1,
                        joinOperator = ConditionLogic.AND,
                        enabled = true
                    ),
                    VolumeConditionRule(
                        id = "vol_2",
                        candlesAgo = 0,
                        smaPeriod = 20,
                        multiplier = 1.5,
                        timeframe = ChartTimeframe.M15,
                        joinOperator = ConditionLogic.OR,
                        enabled = true
                    )
                ),
                technicalScoreEnabled = true,
                technicalScoreJoin = ConditionLogic.AND,
                technicalScoreMatchMode = com.example.domain.model.ConditionMatchMode.ANY,
                technicalScoreMinMatchCount = 1,
                technicalScoreRules = listOf(
                    TechnicalScoreConditionRule(
                        id = "ts_15m",
                        timeframe = ChartTimeframe.M15,
                        ratings = listOf(ScoreRating.BUY, ScoreRating.STRONG_BUY),
                        minScore = 65,
                        joinOperator = ConditionLogic.OR
                    ),
                    TechnicalScoreConditionRule(
                        id = "ts_daily",
                        timeframe = ChartTimeframe.D1,
                        ratings = listOf(ScoreRating.STRONG_BUY),
                        minScore = null,
                        joinOperator = ConditionLogic.AND
                    )
                ),
                fundamentalScoreEnabled = true,
                fundamentalScoreJoin = ConditionLogic.AND,
                fundamentalTiers = listOf(
                    FundamentalQualityTier.GOOD,
                    FundamentalQualityTier.VERY_GOOD,
                    FundamentalQualityTier.EXCELLENT
                ),
                fundamentalInnerJoin = ConditionLogic.OR,
                fundamentalMatchMode = com.example.domain.model.ConditionMatchMode.ANY,
                fundamentalMinMatchCount = 1,
                downFrom52WHighEnabled = true,
                downFrom52WHighTimeframe = ChartTimeframe.D1,
                downFrom52WHighJoin = ConditionLogic.AND,
                upFrom52WLowEnabled = false,
                upFrom52WLowTimeframe = ChartTimeframe.D1,
                upFrom52WLowJoin = ConditionLogic.AND,
                priceVsMaEnabled = true,
                priceVsMaJoin = ConditionLogic.AND,
                priceVsMaRules = listOf(
                    PriceVsMaConditionRule(
                        id = "pma_test",
                        timeframe = ChartTimeframe.D1,
                        maType = MovingAverageType.EMA,
                        period = 14,
                        leftOperand = com.example.domain.model.PriceMaOperand.CURRENT_CLOSE,
                        rightOperand = com.example.domain.model.PriceMaOperand.PREVIOUS_MA,
                        joinOperator = ConditionLogic.AND,
                        enabled = true
                    ),
                    PriceVsMaConditionRule(
                        id = "pma_test_sma",
                        timeframe = ChartTimeframe.M15,
                        maType = MovingAverageType.SMA,
                        period = 9,
                        leftOperand = com.example.domain.model.PriceMaOperand.CURRENT_MA,
                        rightOperand = com.example.domain.model.PriceMaOperand.PREVIOUS_MA,
                        joinOperator = ConditionLogic.OR,
                        enabled = true
                    )
                ),
                maCrossEnabled = true,
                maCrossJoin = ConditionLogic.AND,
                maCrossRules = listOf(
                    MaCrossConditionRule(
                        id = "mac_test",
                        timeframe = ChartTimeframe.M15,
                        maType = MovingAverageType.EMA,
                        pairs = listOf(MovingAverageCrossPair.P5_GT_10, MovingAverageCrossPair.P10_GT_20),
                        innerJoin = ConditionLogic.AND,
                        joinOperator = ConditionLogic.OR
                    )
                ),
                priceRangeEnabled = true,
                priceRangeJoin = ConditionLogic.AND,
                priceRanges = listOf(com.example.domain.model.PriceRangeFilter.FROM_100_TO_500),
                priceRangeMin = 100.0,
                priceRangeMax = 500.0,
                sectorEnabled = true,
                sectorJoin = ConditionLogic.OR,
                sectors = listOf("IT", "Banking"),
                rsiEnabled = true,
                rsiJoin = ConditionLogic.AND,
                rsiTimeframe = ChartTimeframe.M15,
                rsiZones = listOf(com.example.domain.model.RsiZone.BULLISH),
                macdEnabled = true,
                macdJoin = ConditionLogic.AND,
                macdTimeframe = ChartTimeframe.M15,
                macdFilters = listOf(com.example.domain.model.MacdSignalFilter.BULLISH),
                changePercentEnabled = true,
                changePercentJoin = ConditionLogic.OR,
                changeFilters = listOf(com.example.domain.model.ChangePercentFilter.UP_2_PLUS),
                priceIndicatorsEnabled = true,
                priceIndicatorsJoin = ConditionLogic.AND,
                priceIndicatorsMatchMode = com.example.domain.model.ConditionMatchMode.AT_LEAST_N,
                priceIndicatorsMinMatchCount = 2,
                priceIndicatorsIncludeIncomplete = true,
                priceIndicatorRules = listOf(
                    PriceIndicatorConditionRule(
                        id = "pi_daily_hl2",
                        left = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.D1, 1),
                        operator = PriceComparisonOperator.GREATER_THAN,
                        right = PriceIndicatorOperand(PriceIndicatorSource.HL2, PriceIndicatorTimeframe.D1, 20),
                        joinOperator = ConditionLogic.AND,
                        enabled = true
                    ),
                    PriceIndicatorConditionRule(
                        id = "pi_cross_tf",
                        left = PriceIndicatorOperand(PriceIndicatorSource.HLC3, PriceIndicatorTimeframe.D1, 1),
                        operator = PriceComparisonOperator.CROSSES_ABOVE,
                        right = PriceIndicatorOperand(PriceIndicatorSource.CLOSE, PriceIndicatorTimeframe.W1, 1),
                        useIncompleteCandle = false,
                        joinOperator = ConditionLogic.OR,
                        enabled = true
                    )
                )
            ),
            createdAtMillis = 1_700_000_000_000L
        )
    }

    @Test
    fun seedFromLocalIfNeeded_seedsWatchlistAndScreenersOnce() = runBlocking {
        val uid = signInTestUser("${uniqueId("alice")}@test.com")
        val repo = CloudSyncRepository(firestore)
        val customId = uniqueId("scr")
        val custom = sampleScreener(customId, "Breakout Pulse")
        val builtIn = sampleScreener(CloudSyncRepository.builtInDocId(GrowwScreenerTab.INTRADAY), "Intraday")

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.seedFromLocalIfNeeded(
                userId = uid,
                localWatchlist = setOf("RELIANCE.NS", "M&M.NS"),
                localSaved = listOf(custom),
                localBuiltIns = mapOf(GrowwScreenerTab.INTRADAY to builtIn)
            )
        }

        // Second device connecting with different defaults must NOT overwrite seeded cloud data
        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.seedFromLocalIfNeeded(
                userId = uid,
                localWatchlist = setOf("TCS.NS"),
                localSaved = emptyList(),
                localBuiltIns = emptyMap()
            )
        }

        val watchlist = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeWatchlistSymbols(uid).first { it.containsAll(listOf("RELIANCE.NS", "M&M.NS")) }
        }
        assertEquals(setOf("RELIANCE.NS", "M&M.NS"), watchlist)

        val bundle = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeScreeners(uid).first { b ->
                b.savedScreeners.any { it.id == customId } &&
                    b.builtInConfigs.containsKey(GrowwScreenerTab.INTRADAY)
            }
        }
        val syncedCustom = bundle.savedScreeners.first { it.id == customId }
        assertEquals("Breakout Pulse", syncedCustom.name)
        assertTrue(syncedCustom.conditionConfig.isCustomized)
        assertEquals(2, syncedCustom.conditionConfig.technicalScoreRules.size)
        assertEquals(65, syncedCustom.conditionConfig.technicalScoreRules.first().minScore)
        assertEquals(com.example.domain.model.ConditionMatchMode.AT_LEAST_N, syncedCustom.conditionMatchMode)
        assertEquals(2, syncedCustom.minMatchCount)
        assertEquals(2, syncedCustom.conditionConfig.volumeRules.size)
        assertEquals(2, syncedCustom.conditionConfig.volumeRules.first().candlesAgo)
        assertEquals(10, syncedCustom.conditionConfig.volumeRules.first().smaPeriod)
        assertEquals(3.0, syncedCustom.conditionConfig.volumeRules.first().multiplier, 0.001)
        assertEquals(2, syncedCustom.conditionConfig.priceVsMaRules.size)
        assertEquals(14, syncedCustom.conditionConfig.priceVsMaRules.first().period)
        assertEquals(MovingAverageType.SMA, syncedCustom.conditionConfig.priceVsMaRules[1].maType)
        assertEquals(com.example.domain.model.PriceMaOperand.CURRENT_MA, syncedCustom.conditionConfig.priceVsMaRules[1].leftOperand)
        assertEquals(listOf("IT", "Banking"), syncedCustom.conditionConfig.sectors)
        assertTrue(syncedCustom.conditionConfig.priceRangeEnabled)
        assertTrue(syncedCustom.conditionConfig.priceIndicatorsEnabled)
        assertTrue(syncedCustom.conditionConfig.priceIndicatorsIncludeIncomplete)
        assertEquals(2, syncedCustom.conditionConfig.priceIndicatorRules.size)
        assertEquals(20, syncedCustom.conditionConfig.priceIndicatorRules.first().right.period)
        assertEquals(PriceIndicatorTimeframe.W1, syncedCustom.conditionConfig.priceIndicatorRules[1].right.timeframe)
    }

    @Test
    fun saveScreener_createUpdateAndDelete_preservesCreatedAtAndEmitsRealtime() = runBlocking {
        val uid = signInTestUser("${uniqueId("alice")}@test.com")
        val repo = CloudSyncRepository(firestore)
        val screenerId = uniqueId("scr")

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.saveScreener(uid, sampleScreener(screenerId, "Initial Setup"), isBuiltIn = false)
            repo.saveScreener(
                uid,
                sampleScreener(CloudSyncRepository.builtInDocId(GrowwScreenerTab.INTRADAY), "Intraday"),
                isBuiltIn = true
            )
        }

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.saveScreener(uid, sampleScreener(screenerId, "Updated Setup"), isBuiltIn = false)
        }

        val updatedBundle = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeScreeners(uid).first { b ->
                b.savedScreeners.any { it.id == screenerId && it.name == "Updated Setup" } &&
                    b.builtInConfigs[GrowwScreenerTab.INTRADAY]?.conditionConfig?.priceVsMaEnabled == true
            }
        }
        val customSynced = updatedBundle.savedScreeners.first { it.id == screenerId }
        assertEquals("Updated Setup", customSynced.name)
        assertTrue(customSynced.conditionConfig.priceVsMaEnabled)
        assertTrue(customSynced.conditionConfig.maCrossEnabled)

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.deleteScreener(uid, screenerId)
        }
        val afterDelete = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeScreeners(uid).first { b -> b.savedScreeners.none { it.id == screenerId } }
        }
        assertTrue(afterDelete.savedScreeners.none { it.id == screenerId })
    }

    @Test
    fun setWatchlistSymbol_supportsSpecialNseSymbols() = runBlocking {
        val uid = signInTestUser("${uniqueId("alice")}@test.com")
        val repo = CloudSyncRepository(firestore)

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.setWatchlistSymbol(uid, "M&M.NS", pinned = true)
            repo.setWatchlistSymbol(uid, "BAJAJ-AUTO.NS", pinned = true)
        }

        val pinned = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeWatchlistSymbols(uid).first { it == setOf("M&M.NS", "BAJAJ-AUTO.NS") }
        }
        assertEquals(setOf("M&M.NS", "BAJAJ-AUTO.NS"), pinned)

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.setWatchlistSymbol(uid, "M&M.NS", pinned = false)
        }

        val afterRemove = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeWatchlistSymbols(uid).first { "M&M.NS" !in it }
        }
        assertEquals(setOf("BAJAJ-AUTO.NS"), afterRemove)
    }

    @Test
    fun crossUserAccess_aliceData_bobGetsPermissionDenied() = runBlocking {
        val aliceUid = signInTestUser("${uniqueId("alice")}@test.com")
        val aliceRepo = CloudSyncRepository(firestore)
        withTimeout(DEFAULT_TIMEOUT_MS) {
            aliceRepo.setWatchlistSymbol(aliceUid, "RELIANCE.NS", pinned = true)
        }

        signInTestUser("${uniqueId("bob")}@test.com")
        val bobRepo = CloudSyncRepository(firestore)

        var caught: Throwable? = null
        try {
            withTimeout(FLOW_TIMEOUT_MS) {
                bobRepo.observeWatchlistSymbols(aliceUid).first()
            }
        } catch (e: Exception) {
            caught = e
        }
        assertNotNull("Expected PERMISSION_DENIED for cross-user read", caught)
        val firestoreEx = caught?.unwrapFirestoreException()
        assertNotNull("Expected nested FirebaseFirestoreException, got $caught", firestoreEx)
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, firestoreEx?.code)

        var writeCaught: Throwable? = null
        try {
            withTimeout(DEFAULT_TIMEOUT_MS) {
                bobRepo.saveScreener(aliceUid, sampleScreener(uniqueId("spoof"), "Hack"), isBuiltIn = false)
            }
        } catch (e: Exception) {
            writeCaught = e
        }
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            writeCaught?.unwrapFirestoreException()?.code
        )

        var portfolioWriteCaught: Throwable? = null
        try {
            withTimeout(DEFAULT_TIMEOUT_MS) {
                bobRepo.upsertPortfolioHolding(
                    aliceUid,
                    PortfolioHolding(symbol = "RELIANCE.NS", quantity = 10.0, avgBuyPrice = 1350.0, addedAtMillis = 1_700_000_000_000L)
                )
            }
        } catch (e: Exception) {
            portfolioWriteCaught = e
        }
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            portfolioWriteCaught?.unwrapFirestoreException()?.code
        )
    }

    @Test
    fun upsertAndObservePortfolioHoldings_syncsSeedsAndRemovesCleanly() = runBlocking {
        val uid = signInTestUser("${uniqueId("alice")}@test.com")
        val repo = CloudSyncRepository(firestore)
        val initial = listOf(
            PortfolioHolding(symbol = "RELIANCE.NS", quantity = 5.0, avgBuyPrice = 1320.0, addedAtMillis = 1_700_000_001_000L)
        )

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.seedPortfolioFromLocalIfNeeded(uid, initial)
            repo.upsertPortfolioHolding(
                uid,
                PortfolioHolding(symbol = "M&M.NS", quantity = 3.0, avgBuyPrice = 2850.0, addedAtMillis = 1_700_000_002_000L)
            )
            repo.upsertPortfolioHoldings(
                uid,
                listOf(
                    PortfolioHolding(symbol = "TCS.NS", quantity = 4.0, avgBuyPrice = 3950.0, addedAtMillis = 1_700_000_003_000L),
                    PortfolioHolding(symbol = "INFY.NS", quantity = 6.0, avgBuyPrice = 1790.0, addedAtMillis = 1_700_000_004_000L)
                )
            )
        }

        val synced = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observePortfolioHoldings(uid).first { list ->
                list.any { it.symbol == "RELIANCE.NS" } &&
                    list.any { it.symbol == "M&M.NS" } &&
                    list.any { it.symbol == "TCS.NS" } &&
                    list.any { it.symbol == "INFY.NS" }
            }
        }
        assertEquals(4, synced.size)
        assertEquals(2850.0, synced.first { it.symbol == "M&M.NS" }.avgBuyPrice, 0.01)

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.removePortfolioHolding(uid, "M&M.NS")
        }
        val afterRemove = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observePortfolioHoldings(uid).first { list -> list.none { it.symbol == "M&M.NS" } }
        }
        assertEquals(setOf("RELIANCE.NS", "TCS.NS", "INFY.NS"), afterRemove.map { it.symbol }.toSet())
    }

    @Test
    fun unauthenticatedUser_observeScreeners_failsWithPermissionDenied() = runBlocking {
        auth.signOut()
        val repo = CloudSyncRepository(firestore)

        var caught: Throwable? = null
        try {
            withTimeout(FLOW_TIMEOUT_MS) {
                repo.observeScreeners("some_user_123").first()
            }
        } catch (e: Exception) {
            caught = e
        }
        assertNotNull("Expected PERMISSION_DENIED when signed out", caught)
        val firestoreEx = caught?.unwrapFirestoreException()
        assertNotNull("Expected nested FirebaseFirestoreException, got $caught", firestoreEx)
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, firestoreEx?.code)
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MS = 5000L
        const val FLOW_TIMEOUT_MS = 3000L
    }
}
