package com.example.domain.indicator

import java.util.Locale
import com.example.domain.model.ChangePercentFilter
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.DynamicIndicatorMetric
import com.example.domain.model.DynamicIndicatorRule
import com.example.domain.model.FundamentalGrowthConditionRule
import com.example.domain.model.FundamentalGrowthMetric
import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MacdSignalFilter
import com.example.domain.model.MaCrossConditionRule
import com.example.domain.model.MarginFilterMetric
import com.example.domain.model.MarginScoreConditionRule
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketCapConditionRule
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.MovingAveragePeriod
import com.example.domain.model.MovingAverageType
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PdfComparisonOperator
import com.example.data.repository.TechnicalScoreHub
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.PriceMaComparisonOperator
import com.example.domain.model.PriceMaOperand
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.ReturnPeriod
import com.example.domain.model.ReturnPeriodConditionRule
import com.example.domain.model.RsiZone
import com.example.domain.model.RuleComparisonOperator
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerConditionInstance
import com.example.domain.model.ScreenerConditionType
import com.example.domain.model.ScreenerFilterGroup
import com.example.domain.model.UnifiedScoreGateRule
import com.example.domain.model.UnifiedScoreMetric
import com.example.domain.model.inlineUnifiedScoreMetric
import com.example.domain.model.toPriceIndicatorTimeframe
import com.example.domain.model.ScreenerPreset
import com.example.domain.model.ShareholdingQoqConditionRule
import com.example.domain.model.ShareholdingQoqMetric
import com.example.domain.model.SortOption
import com.example.data.repository.QuoteHub
import com.example.data.repository.VolumeGainerEngine
import com.example.domain.model.VolumeConditionRule
import com.example.domain.model.VolumeGainerOperator
import com.example.domain.model.VolumeGainerPresetMetric
import com.example.domain.model.VolumeSmaConditionRule
import com.example.domain.model.VolumeWeekAvgFilter
import com.example.domain.model.Week52ConditionRule
import com.example.domain.model.Week52HighFilter
import com.example.domain.model.Week52LowFilter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class ScreenerCriteria(
    val screenerTab: GrowwScreenerTab = GrowwScreenerTab.INTRADAY,
    val query: String = "",
    val timeframe: ChartTimeframe = ChartTimeframe.M5,
    val conditionLogic: ConditionLogic = ConditionLogic.AND,
    val marketCapMin: MarketCapMinFilter = MarketCapMinFilter.ABOVE_1000_CR,
    val selectedPresets: Set<ScreenerPreset> = emptySet(),
    val selectedCaps: Set<MarketCapCategory> = emptySet(),
    val selectedSectors: Set<String> = emptySet(),
    val selectedRsiZones: Set<RsiZone> = emptySet(),
    val selectedMacdFilters: Set<MacdSignalFilter> = emptySet(),
    val selectedChanges: Set<ChangePercentFilter> = emptySet(),
    val selectedVolWeekAvgs: Set<VolumeWeekAvgFilter> = emptySet(),
    val selected52WHighs: Set<Week52HighFilter> = emptySet(),
    val selected52WLows: Set<Week52LowFilter> = emptySet(),
    val selectedTsRatings: Set<ScoreRating> = emptySet(),
    val selectedFsRatings: Set<ScoreRating> = emptySet(),
    val sortOption: SortOption = SortOption.CHANGE_DESC,
    val conditionConfig: ScreenerConditionConfig = ScreenerConditionConfig(),
    val conditionMatchMode: ConditionMatchMode = ConditionMatchMode.ALL,
    val minMatchCount: Int = 1,
    val selectedPriceRanges: Set<PriceRangeFilter> = emptySet(),
    val basePoolMode: String = com.example.domain.model.ScreenerBasePool.FULL_UNIVERSE
) {
    val effectiveMatchMode: ConditionMatchMode
        get() = when {
            conditionConfig.isCustomized -> conditionConfig.overallMatchMode
            conditionMatchMode != ConditionMatchMode.ALL -> conditionMatchMode
            conditionLogic == ConditionLogic.OR -> ConditionMatchMode.ANY
            else -> ConditionMatchMode.ALL
        }

    val effectiveMinMatchCount: Int
        get() = if (conditionConfig.isCustomized) {
            conditionConfig.overallMinMatchCount
        } else {
            minMatchCount
        }

    val activeConditionCountForMatch: Int
        get() = if (conditionConfig.isCustomized) {
            conditionConfig.enabledSectionCount()
        } else {
            listOfNotNull(
                selectedPresets.takeIf { it.isNotEmpty() },
                selectedCaps.takeIf { it.isNotEmpty() },
                selectedSectors.takeIf { it.isNotEmpty() },
                selectedPriceRanges.takeIf { it.isNotEmpty() },
                selectedRsiZones.takeIf { it.isNotEmpty() },
                selectedMacdFilters.takeIf { it.isNotEmpty() },
                selectedChanges.takeIf { it.isNotEmpty() },
                selectedVolWeekAvgs.takeIf { it.isNotEmpty() },
                selected52WHighs.takeIf { it.isNotEmpty() },
                selected52WLows.takeIf { it.isNotEmpty() },
                selectedTsRatings.takeIf { it.isNotEmpty() },
                selectedFsRatings.takeIf { it.isNotEmpty() }
            ).size
        }

    val matchSummaryBadge: String
        get() {
            val root = conditionConfig.rootNode
            if (conditionConfig.isCustomized && root != null) {
                val activeSubs = root.children.filterIsInstance<com.example.domain.model.ScreenerNode.Group>()
                    .filter { it.isActive && it.children.isNotEmpty() }
                return when {
                    !root.isActive || root.children.isEmpty() -> "ALL"
                    activeSubs.size >= 2 -> {
                        val modeLabel = when (root.matchMode) {
                            com.example.domain.model.AstMatchMode.ALL -> "AND"
                            com.example.domain.model.AstMatchMode.ANY -> "OR"
                            com.example.domain.model.AstMatchMode.NONE -> "NONE"
                            com.example.domain.model.AstMatchMode.AT_LEAST_N -> "ANY ${root.minMatches}"
                        }
                        "${activeSubs.size} Groups • $modeLabel"
                    }
                    else -> {
                        val target = if (activeSubs.size == 1) activeSubs.first() else root
                        val cnt = target.children.count { it.isActive }.coerceAtLeast(1)
                        when (target.matchMode) {
                            com.example.domain.model.AstMatchMode.ALL -> "ALL"
                            com.example.domain.model.AstMatchMode.ANY -> "ANY"
                            com.example.domain.model.AstMatchMode.NONE -> "NONE"
                            com.example.domain.model.AstMatchMode.AT_LEAST_N -> "ANY ${target.minMatches.coerceIn(1, cnt)}/$cnt"
                        }
                    }
                }
            }
            if (conditionConfig.isCustomized && conditionConfig.hasFilterGroups()) {
                val activeGroups = conditionConfig.filterGroups.filter { g -> g.enabled && g.conditions.any { it.enabled } }
                return when {
                    activeGroups.isEmpty() -> "ALL"
                    activeGroups.size == 1 -> {
                        val g = activeGroups.first()
                        val cnt = g.activeConditionCount().coerceAtLeast(1)
                        when (g.matchMode) {
                            ConditionMatchMode.ALL -> "ALL"
                            ConditionMatchMode.ANY -> "ANY"
                            ConditionMatchMode.AT_LEAST_N -> "ANY ${g.minPassN.coerceIn(1, cnt)}/$cnt"
                        }
                    }
                    else -> {
                        val joinLabel = if (conditionConfig.groupJoinMode == ConditionLogic.OR) "OR" else "AND"
                        "${activeGroups.size} Groups • $joinLabel"
                    }
                }
            }
            return when (effectiveMatchMode) {
                ConditionMatchMode.ALL -> "ALL"
                ConditionMatchMode.ANY -> "ANY"
                ConditionMatchMode.AT_LEAST_N -> {
                    val total = activeConditionCountForMatch
                    if (total > 0) {
                        "ANY ${effectiveMinMatchCount.coerceIn(1, total)}/$total"
                    } else {
                        "ANY ${effectiveMinMatchCount.coerceAtLeast(1)}"
                    }
                }
            }
        }

    val activeFilterCount: Int
        get() = if (conditionConfig.isCustomized) {
            conditionConfig.enabledSectionCount()
        } else {
            listOfNotNull(
                marketCapMin.takeIf { it != MarketCapMinFilter.ALL },
                selectedCaps.takeIf { it.isNotEmpty() },
                selectedSectors.takeIf { it.isNotEmpty() },
                selectedPriceRanges.takeIf { it.isNotEmpty() },
                selectedRsiZones.takeIf { it.isNotEmpty() },
                selectedMacdFilters.takeIf { it.isNotEmpty() },
                selectedChanges.takeIf { it.isNotEmpty() },
                selectedVolWeekAvgs.takeIf { it.isNotEmpty() },
                selected52WHighs.takeIf { it.isNotEmpty() },
                selected52WLows.takeIf { it.isNotEmpty() },
                selectedTsRatings.takeIf { it.isNotEmpty() },
                selectedFsRatings.takeIf { it.isNotEmpty() }
            ).size
        }

    fun defaultSaveName(): String {
        val parts = buildList {
            add(screenerTab.label)
            if (conditionConfig.isCustomized) {
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.VOLUME)) add("Vol")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.VOLUME_SMA)) add("VolSMA")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.TECHNICAL_SCORE)) add("TS")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.FUNDAMENTAL_SCORE)) add("FS")
                if (conditionConfig.sectorEnabled && conditionConfig.sectors.isNotEmpty()) {
                    add(conditionConfig.sectors.first())
                }
                if (conditionConfig.priceRangeEnabled) add("Price")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.PRICE_VS_MA)) add("Close>MA")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.MA_CROSS)) add("MA Cross")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.PRICE_INDICATORS)) add("Price Ind")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.SHAREHOLDING_QOQ)) add("F%")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.RETURN_PERIODS)) add("RS")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.MARGIN_SCORE)) add("MS")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.UNIFIED_SCORE_GATE)) add("5-Score")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.DYNAMIC_INDICATORS)) add("Dynamic")
                if (conditionConfig.hasEnabledConditionType(ScreenerConditionType.SPECIFIC_ATTRIBUTE)) add("SSA")
                if (conditionConfig.hasFilterGroups() || conditionConfig.overallMatchMode != ConditionMatchMode.ALL) {
                    add(matchSummaryBadge)
                }
            } else {
                if (selectedPresets.isNotEmpty()) {
                    add(selectedPresets.first().label)
                } else if (selectedTsRatings.isNotEmpty()) {
                    add("TS ${selectedTsRatings.joinToString("/") { it.shortCode }}")
                } else if (selectedFsRatings.isNotEmpty()) {
                    add("FS ${selectedFsRatings.joinToString("/") { it.shortCode }}")
                } else if (selectedSectors.isNotEmpty()) {
                    add(selectedSectors.first())
                }
                add(timeframe.label)
            }
        }
        return parts.joinToString(" • ")
    }

    fun toSavedScreener(
        id: String,
        name: String,
        createdAtMillis: Long
    ): SavedScreener = SavedScreener(
        id = id,
        name = name.trim(),
        screenerTab = screenerTab,
        timeframe = timeframe,
        conditionLogic = conditionLogic,
        marketCapMin = marketCapMin,
        selectedPresets = selectedPresets.toList(),
        selectedCaps = selectedCaps.toList(),
        selectedSectors = selectedSectors.toList(),
        selectedRsiZones = selectedRsiZones.toList(),
        selectedMacdFilters = selectedMacdFilters.toList(),
        selectedChanges = selectedChanges.toList(),
        selectedVolWeekAvgs = selectedVolWeekAvgs.toList(),
        selected52WHighs = selected52WHighs.toList(),
        selected52WLows = selected52WLows.toList(),
        selectedTsRatings = selectedTsRatings.toList(),
        selectedFsRatings = selectedFsRatings.toList(),
        sortOption = sortOption,
        conditionConfig = conditionConfig,
        createdAtMillis = createdAtMillis,
        conditionMatchMode = conditionMatchMode,
        minMatchCount = minMatchCount,
        selectedPriceRanges = selectedPriceRanges.toList(),
        basePoolMode = basePoolMode
    )
}

fun SavedScreener.toCriteria(query: String = ""): ScreenerCriteria = ScreenerCriteria(
    screenerTab = screenerTab,
    query = query,
    timeframe = timeframe,
    conditionLogic = conditionLogic,
    marketCapMin = marketCapMin,
    selectedPresets = selectedPresets.toSet(),
    selectedCaps = selectedCaps.toSet(),
    selectedSectors = selectedSectors.toSet(),
    selectedRsiZones = selectedRsiZones.toSet(),
    selectedMacdFilters = selectedMacdFilters.toSet(),
    selectedChanges = selectedChanges.toSet(),
    selectedVolWeekAvgs = selectedVolWeekAvgs.toSet(),
    selected52WHighs = selected52WHighs.toSet(),
    selected52WLows = selected52WLows.toSet(),
    selectedTsRatings = selectedTsRatings.toSet(),
    selectedFsRatings = selectedFsRatings.toSet(),
    sortOption = sortOption,
    conditionConfig = conditionConfig,
    conditionMatchMode = conditionMatchMode,
    minMatchCount = minMatchCount,
    selectedPriceRanges = selectedPriceRanges.toSet(),
    basePoolMode = if (isSystemMaster) {
        com.example.domain.model.ScreenerBasePool.FULL_UNIVERSE
    } else {
        com.example.domain.model.ScreenerBasePool.normalize(basePoolMode)
    }
)

fun defaultCriteriaForTab(tab: GrowwScreenerTab, query: String = ""): ScreenerCriteria = ScreenerCriteria(
    screenerTab = tab,
    query = query,
    sortOption = when (tab) {
        GrowwScreenerTab.INTRADAY -> SortOption.CHANGE_DESC
        GrowwScreenerTab.MOST_BOUGHT -> SortOption.POPULARITY_DESC
        GrowwScreenerTab.MTF_MOST_TRADED -> SortOption.TRADED_VALUE_DESC
        GrowwScreenerTab.VOLUME_SHOCKERS -> SortOption.VOL_WEEK_AVG_DESC
    }
)

object ScreenerEvaluator {

    private val WHITESPACE_REGEX = Regex("\\s+")

    private fun isMostBoughtStock(stock: IntradayStock): Boolean {
        if (stock.metadata.isGrowwMostBought) return true
        if (stock.lastPrice < 5.0) return false
        val tradedValueInr = stock.lastPrice * stock.volume.toDouble()
        return tradedValueInr >= 10_000_000.0 ||
            stock.volume >= 100_000L ||
            stock.weekAvgVolume >= 150_000L ||
            (stock.changePercent > 0.0 && stock.volume >= 25_000L && stock.metadata.marketCapCr >= 250L)
    }

    private fun isMtfTradedStock(stock: IntradayStock): Boolean {
        if (stock.metadata.mtfLeverage != null) return true
        if (stock.lastPrice < 10.0 || stock.metadata.marketCapCr < 500L) return false
        val tradedValueInr = stock.lastPrice * stock.volume.toDouble()
        return tradedValueInr >= 5_000_000.0 ||
            stock.volume >= 50_000L ||
            stock.weekAvgVolume >= 50_000L ||
            stock.dailyWeekAvgVolume >= 50_000L
    }

    fun filterAndSort(
        stocks: List<IntradayStock>,
        c: ScreenerCriteria,
        alreadyDeduplicated: Boolean = false
    ): List<IntradayStock> {
        val uniqueStocks = if (alreadyDeduplicated) {
            stocks
        } else {
            ExchangeDeduplicator.deduplicateDomainStocks(stocks)
        }
        val q = c.query.trim().lowercase()
        val queryTokens = if (q.isEmpty()) emptyList() else q.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        val hasPositiveVolumeMovers = c.screenerTab == GrowwScreenerTab.VOLUME_SHOCKERS &&
            uniqueStocks.any { it.volumeVsWeekAvgPercent > 0.0 || it.technicals.volumeRatio >= 1.05 }
        val hasMostBoughtMatches = c.screenerTab == GrowwScreenerTab.MOST_BOUGHT &&
            uniqueStocks.any(::isMostBoughtStock)
        val hasMtfMatches = c.screenerTab == GrowwScreenerTab.MTF_MOST_TRADED &&
            uniqueStocks.any(::isMtfTradedStock)

        val hasAnyBasicFilter = c.selectedPresets.isNotEmpty() ||
            c.selectedCaps.isNotEmpty() ||
            c.selectedSectors.isNotEmpty() ||
            c.selectedPriceRanges.isNotEmpty() ||
            c.selectedRsiZones.isNotEmpty() ||
            c.selectedMacdFilters.isNotEmpty() ||
            c.selectedChanges.isNotEmpty() ||
            c.selectedVolWeekAvgs.isNotEmpty() ||
            c.selected52WHighs.isNotEmpty() ||
            c.selected52WLows.isNotEmpty() ||
            c.selectedTsRatings.isNotEmpty() ||
            c.selectedFsRatings.isNotEmpty()

        val hasStrictConditionTree = c.conditionConfig.isCustomized &&
            (c.conditionConfig.rootNode != null || c.conditionConfig.hasFilterGroups())

        val filtered = uniqueStocks.filter { stock ->
            if (q.isNotEmpty() && !matchesSearchQuery(stock, q, queryTokens)) return@filter false

            if (hasStrictConditionTree) {
                return@filter runCatching { evaluateConditionConfig(stock, c.conditionConfig) }.getOrDefault(false)
            }

            val matchesTab = when (c.screenerTab) {
                GrowwScreenerTab.INTRADAY -> true
                GrowwScreenerTab.MOST_BOUGHT -> if (hasMostBoughtMatches) isMostBoughtStock(stock) else true
                GrowwScreenerTab.MTF_MOST_TRADED -> if (hasMtfMatches) isMtfTradedStock(stock) else true
                GrowwScreenerTab.VOLUME_SHOCKERS -> {
                    if (hasPositiveVolumeMovers) {
                        stock.volumeVsWeekAvgPercent > 0.0 || stock.technicals.volumeRatio >= 1.05
                    } else {
                        true
                    }
                }
            }
            if (!matchesTab) return@filter false

            if (c.conditionConfig.isCustomized) {
                val activeTech = stock.technicalsByTimeframe[c.timeframe] ?: stock.technicals
                val presetPass = c.selectedPresets.isEmpty() || c.selectedPresets.any { matchesPreset(stock, it, c.timeframe) }
                val rsiPass = c.selectedRsiZones.isEmpty() || c.selectedRsiZones.any { matchesRsiZone(activeTech.rsi14, it) }
                val macdPass = c.selectedMacdFilters.isEmpty() || c.selectedMacdFilters.any { matchesMacdFilter(activeTech.isMacdBullish, it) }
                val conditionPass = runCatching { evaluateConditionConfig(stock, c.conditionConfig) }.getOrDefault(false)
                return@filter presetPass && rsiPass && macdPass && conditionPass
            }

            if (c.marketCapMin != MarketCapMinFilter.ALL && stock.metadata.marketCapCr <= c.marketCapMin.minCrores) {
                return@filter false
            }

            if (!hasAnyBasicFilter) return@filter true

            val activeTech = stock.technicalsByTimeframe[c.timeframe] ?: stock.technicals

            // Each condition category evaluates true if the stock satisfies ANY of its selected attributes.
            // Multiple active condition categories combine via Match ALL, Match ANY, or Match at least N.
            val conditions = ArrayList<Boolean>(12)
            if (c.selectedPresets.isNotEmpty()) {
                conditions.add(c.selectedPresets.any { matchesPreset(stock, it, c.timeframe) })
            }
            if (c.selectedCaps.isNotEmpty()) {
                conditions.add(stock.metadata.marketCapCategory in c.selectedCaps)
            }
            if (c.selectedSectors.isNotEmpty()) {
                conditions.add(stock.metadata.sector in c.selectedSectors)
            }
            if (c.selectedPriceRanges.isNotEmpty()) {
                conditions.add(c.selectedPriceRanges.any { matchesPriceRange(stock.lastPrice, it) })
            }
            if (c.selectedRsiZones.isNotEmpty()) {
                conditions.add(c.selectedRsiZones.any { matchesRsiZone(activeTech.rsi14, it) })
            }
            if (c.selectedMacdFilters.isNotEmpty()) {
                conditions.add(c.selectedMacdFilters.any { matchesMacdFilter(activeTech.isMacdBullish, it) })
            }
            if (c.selectedChanges.isNotEmpty()) {
                conditions.add(c.selectedChanges.any { matchesChangeFilter(stock.changePercent, it) })
            }
            if (c.selectedVolWeekAvgs.isNotEmpty()) {
                conditions.add(c.selectedVolWeekAvgs.any { evaluateVolumeSurge(stock, it) })
            }
            if (c.selected52WHighs.isNotEmpty()) {
                conditions.add(
                    c.selected52WHighs.any { h ->
                        when (h) {
                            Week52HighFilter.ALL -> true
                            Week52HighFilter.NEAR_HIGH -> stock.downFrom52WHighPercent >= -5.0
                            Week52HighFilter.PULLBACK_5_15 -> stock.downFrom52WHighPercent in -15.0..-5.0
                            Week52HighFilter.DEEP_DISCOUNT -> stock.downFrom52WHighPercent < -15.0
                        }
                    }
                )
            }
            if (c.selected52WLows.isNotEmpty()) {
                conditions.add(
                    c.selected52WLows.any { l ->
                        when (l) {
                            Week52LowFilter.ALL -> true
                            Week52LowFilter.NEAR_LOW -> stock.upFrom52WLowPercent <= 15.0
                            Week52LowFilter.RECOVERY_15_40 -> stock.upFrom52WLowPercent in 15.0..40.0
                            Week52LowFilter.STRONG_UPTREND -> stock.upFrom52WLowPercent > 40.0
                        }
                    }
                )
            }
            if (c.selectedTsRatings.isNotEmpty()) {
                conditions.add(activeTech.technicalRating in c.selectedTsRatings)
            }
            if (c.selectedFsRatings.isNotEmpty()) {
                conditions.add(stock.fundamentalSummary.fundamentalRating in c.selectedFsRatings)
            }

            evaluateMatchCount(conditions, c.effectiveMatchMode, c.effectiveMinMatchCount)
        }

        val symKey: (IntradayStock) -> String = { it.metadata.symbol.trim().uppercase(Locale.US) }
        val sorted = when (c.sortOption) {
            SortOption.CHANGE_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.changePercent }.thenBy(symKey)
            )
            SortOption.CHANGE_ASC -> filtered.sortedWith(
                compareBy<IntradayStock> { it.changePercent }.thenBy(symKey)
            )
            SortOption.VOL_WEEK_AVG_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.volumeVsWeekAvgPercent }.thenBy(symKey)
            )
            SortOption.VG_SCORE_DESC -> {
                val mvgMap = com.example.data.repository.MasterVolumeGainerHub.snapshots.value
                val mvgTf = com.example.data.repository.MasterVolumeGainerHub.globalTimeframe.value
                filtered.sortedWith(
                    compareBy<IntradayStock> {
                        com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.metadata.symbol, mvgTf)?.score == null
                    }.thenByDescending {
                        com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.metadata.symbol, mvgTf)?.score ?: -1
                    }.thenByDescending { it.volumeVsWeekAvgPercent }.thenBy(symKey)
                )
            }
            SortOption.VG_1M_DESC,
            SortOption.VG_5M_DESC,
            SortOption.VG_10M_DESC,
            SortOption.VG_15M_DESC,
            SortOption.VG_30M_DESC,
            SortOption.VG_1H_DESC,
            SortOption.VG_D_DESC,
            SortOption.VG_W_DESC -> {
                val mvgTf = when (c.sortOption) {
                    SortOption.VG_1M_DESC -> com.example.domain.indicator.MvgTimeframe.M1
                    SortOption.VG_5M_DESC -> com.example.domain.indicator.MvgTimeframe.M5
                    SortOption.VG_10M_DESC -> com.example.domain.indicator.MvgTimeframe.M10
                    SortOption.VG_15M_DESC -> com.example.domain.indicator.MvgTimeframe.M15
                    SortOption.VG_30M_DESC -> com.example.domain.indicator.MvgTimeframe.M30
                    SortOption.VG_1H_DESC -> com.example.domain.indicator.MvgTimeframe.H1
                    SortOption.VG_D_DESC -> com.example.domain.indicator.MvgTimeframe.D1
                    else -> com.example.domain.indicator.MvgTimeframe.W1
                }
                val mvgMap = com.example.data.repository.MasterVolumeGainerHub.snapshots.value
                filtered.sortedWith(
                    compareBy<IntradayStock> {
                        com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.metadata.symbol, mvgTf)?.score == null
                    }.thenByDescending {
                        com.example.data.repository.MasterVolumeGainerHub.resolve(mvgMap, it.metadata.symbol, mvgTf)?.score ?: -1
                    }.thenByDescending { it.volumeVsWeekAvgPercent }.thenBy(symKey)
                )
            }
            SortOption.TRADED_VALUE_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.lastPrice * it.volume.toDouble() }.thenBy(symKey)
            )
            SortOption.POPULARITY_DESC -> filtered.sortedWith(
                compareBy<IntradayStock> { it.metadata.mostBoughtRank }
                    .thenByDescending { it.lastPrice * it.volume.toDouble() }
                    .thenByDescending { it.volumeVsWeekAvgPercent }
                    .thenBy(symKey)
            )
            SortOption.DOWN_52W_HIGH_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.downFrom52WHighPercent }.thenBy(symKey)
            )
            SortOption.UP_52W_LOW_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.upFrom52WLowPercent }.thenBy(symKey)
            )
            SortOption.TECH_SCORE_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> {
                    (it.technicalsByTimeframe[c.timeframe] ?: it.technicals).technicalScore
                }.thenBy(symKey)
            )
            SortOption.FUND_SCORE_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.fundamentalSummary.fundamentalScore }.thenBy(symKey)
            )
            SortOption.RETURN_SCORE_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.returnSummary.hasAnyMultiPeriodData }
                    .thenByDescending { it.returnSummary.returnScore }
                    .thenByDescending { it.changePercent }
                    .thenBy(symKey)
            )
            SortOption.PDF_CHANGE_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.shareholdingPdf != null }
                    .thenByDescending { it.shareholdingPdf?.qoqChangePct ?: Double.NEGATIVE_INFINITY }
                    .thenByDescending { it.changePercent }
                    .thenBy(symKey)
            )
            SortOption.VOLUME_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.volume }.thenBy(symKey)
            )
            SortOption.RSI_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> {
                    (it.technicalsByTimeframe[c.timeframe] ?: it.technicals).rsi14
                }.thenBy(symKey)
            )
            SortOption.PRICE_DESC -> filtered.sortedWith(
                compareByDescending<IntradayStock> { it.lastPrice }.thenBy(symKey)
            )
        }
        return if (q.isEmpty()) {
            sorted
        } else {
            // Preserve the active sort order inside each search relevance tier
            // so exact symbol/ticker & prefix matches surface immediately.
            sorted.sortedBy { searchRelevanceRank(it, q) }
        }
    }

    fun matchesSearchQuery(
        stock: IntradayStock,
        normalizedQuery: String,
        queryTokens: List<String> = if (normalizedQuery.isEmpty()) emptyList() else normalizedQuery.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
    ): Boolean {
        if (normalizedQuery.isEmpty()) return true
        val ticker = stock.metadata.ticker.lowercase()
        val symbol = stock.metadata.symbol.lowercase()
        val companyName = stock.metadata.companyName.lowercase()
        if (ticker.contains(normalizedQuery) || symbol.contains(normalizedQuery) || companyName.contains(normalizedQuery)) {
            return true
        }
        if (queryTokens.size > 1) {
            return queryTokens.all { token ->
                ticker.contains(token) || symbol.contains(token) || companyName.contains(token)
            }
        }
        return false
    }

    private fun searchRelevanceRank(stock: IntradayStock, normalizedQuery: String): Int {
        val ticker = stock.metadata.ticker.lowercase()
        val symbol = stock.metadata.symbol.lowercase()
        val companyName = stock.metadata.companyName.lowercase()
        return when {
            ticker == normalizedQuery || symbol == normalizedQuery -> 0
            ticker.startsWith(normalizedQuery) || symbol.startsWith(normalizedQuery) -> 1
            companyName.startsWith(normalizedQuery) -> 2
            ticker.contains(normalizedQuery) -> 3
            else -> 4
        }
    }

    /**
     * Delegates period/metric resolution strictly to [FundamentalScoreEngine] (single source of truth).
     */
    fun resolveGenuineGrowthPercent(
        metrics: FundamentalMetrics,
        growthMetric: FundamentalGrowthMetric
    ): Double? = FundamentalScoreEngine.evaluatePeriodGrowth(metrics, growthMetric)

    /**
     * Delegates FS Score, PEG Ratio, period `QoQ/QOY/TTM/YOY`, and explicit Growth % rule evaluation
     * strictly to [FundamentalScoreEngine] (single source of truth).
     */
    fun evaluateFundamentalGrowthRule(
        stock: IntradayStock,
        rule: FundamentalGrowthConditionRule
    ): Boolean = FundamentalScoreEngine.evaluateGrowthRule(stock, rule)

    fun compareNumeric(
        actual: Double,
        operator: RuleComparisonOperator,
        x: Double,
        y: Double = x
    ): Boolean {
        if (!actual.isFinite() || !x.isFinite()) return false
        return when (operator) {
            RuleComparisonOperator.GREATER_THAN -> actual > x
            RuleComparisonOperator.LESS_THAN -> actual < x
            RuleComparisonOperator.BETWEEN -> {
                val safeY = if (y.isFinite()) y else x
                val lo = min(x, safeY)
                val hi = max(x, safeY)
                actual in lo..hi
            }
        }
    }

    fun evaluateMarketCapRule(stock: IntradayStock, rule: MarketCapConditionRule): Boolean {
        val mcapCr = stock.metadata.marketCapCr.toDouble()
        if (mcapCr <= 0.0) return false
        return compareNumeric(mcapCr, rule.operator, rule.minCr, rule.maxCr)
    }

    fun evaluateMarketCapGroup(stock: IntradayStock, cfg: ScreenerConditionConfig): Boolean {
        if (!cfg.marketCapEnabled) return true
        val activeRules = cfg.marketCapRules.filter { it.enabled }
        val rulesPass = if (activeRules.isNotEmpty()) {
            evaluateRuleGroup(
                clauses = activeRules.map { rule -> evaluateMarketCapRule(stock, rule) to rule.joinOperator },
                matchMode = cfg.marketCapMatchMode,
                minMatchCount = cfg.marketCapMinMatchCount
            )
        } else {
            cfg.marketCapMin == MarketCapMinFilter.ALL ||
                stock.metadata.marketCapCr > cfg.marketCapMin.minCrores
        }
        val categoryPass = cfg.marketCapCategories.isEmpty() ||
            stock.metadata.marketCapCategory in cfg.marketCapCategories
        return rulesPass && categoryPass
    }

    fun evaluateWeek52HighRule(
        stock: IntradayStock,
        rule: Week52ConditionRule,
        useIncompleteCandle: Boolean = true
    ): Boolean {
        val price = if (useIncompleteCandle) {
            QuoteHub.resolveLiveSnapshot(QuoteHub.sharedLiveQuotes.value, stock.metadata.symbol)
                ?.ltp?.takeIf { it.isFinite() && it > 0.0 }
                ?: stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: stock.candlesByTimeframe[rule.timeframe]?.lastOrNull()?.close
                ?: return false
        } else {
            PriceIndicatorCalculator.candlesForTimeframe(
                stock = stock,
                timeframe = rule.timeframe.toPriceIndicatorTimeframe(),
                useIncompleteCandle = false
            ).lastOrNull()?.close
                ?: stock.candlesByTimeframe[rule.timeframe]?.lastOrNull()?.close
                ?: stock.lastPrice
        }
        val downPct = if (stock.week52High > 0.0) {
            ((stock.week52High - price) / stock.week52High) * 100.0
        } else {
            -stock.downFrom52WHighPercent
        }
        return compareNumeric(downPct, rule.operator, rule.thresholdPercent, rule.maxThresholdPercent)
    }

    fun evaluateWeek52LowRule(
        stock: IntradayStock,
        rule: Week52ConditionRule,
        useIncompleteCandle: Boolean = true
    ): Boolean {
        val price = if (useIncompleteCandle) {
            QuoteHub.resolveLiveSnapshot(QuoteHub.sharedLiveQuotes.value, stock.metadata.symbol)
                ?.ltp?.takeIf { it.isFinite() && it > 0.0 }
                ?: stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: stock.candlesByTimeframe[rule.timeframe]?.lastOrNull()?.close
                ?: return false
        } else {
            PriceIndicatorCalculator.candlesForTimeframe(
                stock = stock,
                timeframe = rule.timeframe.toPriceIndicatorTimeframe(),
                useIncompleteCandle = false
            ).lastOrNull()?.close
                ?: stock.candlesByTimeframe[rule.timeframe]?.lastOrNull()?.close
                ?: stock.lastPrice
        }
        val upPct = if (stock.week52Low > 0.0) {
            ((price - stock.week52Low) / stock.week52Low) * 100.0
        } else {
            stock.upFrom52WLowPercent
        }
        return compareNumeric(upPct, rule.operator, rule.thresholdPercent, rule.maxThresholdPercent)
    }

    private fun evaluateRuleGroup(
        clauses: List<Pair<Boolean, ConditionLogic>>,
        matchMode: ConditionMatchMode?,
        minMatchCount: Int
    ): Boolean {
        if (clauses.isEmpty()) return true
        return if (matchMode != null) {
            evaluateMatchCount(
                results = clauses.map { it.first },
                mode = matchMode,
                minMatchCount = minMatchCount
            )
        } else {
            evaluateJoinedConditions(clauses)
        }
    }

    fun evaluateMatchCount(
        results: List<Boolean>,
        mode: ConditionMatchMode,
        minMatchCount: Int
    ): Boolean {
        if (results.isEmpty()) return true
        return when (mode) {
            ConditionMatchMode.ALL -> results.all { it }
            ConditionMatchMode.ANY -> results.any { it }
            ConditionMatchMode.AT_LEAST_N -> {
                val required = minMatchCount.coerceIn(1, results.size)
                results.count { it } >= required
            }
        }
    }

    private fun comparePdfMetric(
        actual: Double?,
        operator: PdfComparisonOperator,
        threshold: Double
    ): Boolean {
        if (actual == null || !actual.isFinite() || !threshold.isFinite()) return false
        val eps = 1e-6
        return when (operator) {
            PdfComparisonOperator.GREATER_THAN_OR_EQUAL -> actual >= threshold - eps
            PdfComparisonOperator.GREATER_THAN -> actual > threshold + eps
            PdfComparisonOperator.LESS_THAN_OR_EQUAL -> actual <= threshold + eps
            PdfComparisonOperator.LESS_THAN -> actual < threshold - eps
        }
    }

    fun evaluateShareholdingQoqRule(
        stock: IntradayStock,
        rule: ShareholdingQoqConditionRule
    ): Boolean {
        val metric = stock.shareholdingPdf ?: return false
        val actual = when (rule.metric) {
            ShareholdingQoqMetric.FII_QOQ -> metric.fiiQoqPct
            ShareholdingQoqMetric.DII_QOQ -> metric.diiQoqPct
            ShareholdingQoqMetric.PROMOTER_QOQ -> metric.promoterQoqPct
            ShareholdingQoqMetric.PDF_F_PCT -> metric.qoqChangePct
        }
        return comparePdfMetric(actual, rule.operator, rule.thresholdPct)
    }

    fun evaluateShareholdingPdfCondition(
        stock: IntradayStock,
        cfg: ScreenerConditionConfig
    ): Boolean {
        val activeRules = cfg.shareholdingQoqRules.filter { it.enabled }
        if (activeRules.isNotEmpty()) {
            val results = activeRules.map { rule -> evaluateShareholdingQoqRule(stock, rule) }
            return evaluateMatchCount(
                results = results,
                mode = cfg.shareholdingQoqMatchMode,
                minMatchCount = cfg.shareholdingQoqMinMatchCount
            )
        }
        val metric = stock.shareholdingPdf ?: return false
        return comparePdfMetric(metric.qoqChangePct, cfg.shareholdingPdfOperator, cfg.shareholdingPdfThresholdPct)
    }

    fun evaluateMarginScoreRule(
        stock: IntradayStock,
        rule: MarginScoreConditionRule
    ): Boolean {
        val summary = UnifiedScoreEngine.resolveOrCompute(stock).msSummary
        val actual = when (rule.metric) {
            MarginFilterMetric.MARGIN_SCORE -> if (summary.hasData) summary.score.toDouble() else null
            MarginFilterMetric.OPM_PCT -> summary.opmPct
            MarginFilterMetric.NPM_PCT -> summary.npmPct
            MarginFilterMetric.EBITDA_PCT -> summary.ebitdaMarginPct
            MarginFilterMetric.MARGIN_DELTA_PCT -> summary.marginDeltaPct
        } ?: return false
        return compareNumeric(actual, rule.operator, rule.threshold, rule.threshold)
    }

    fun evaluateReturnPeriodRule(
        stock: IntradayStock,
        rule: ReturnPeriodConditionRule
    ): Boolean {
        val actual = UnifiedScoreEngine.resolveOrCompute(stock).rsSummary.valueFor(rule.period)
            ?: if (rule.period == ReturnPeriod.D1) stock.changePercent else return false
        if (!actual.isFinite()) return false
        val threshold = rule.thresholdPercent
        return when (rule.operator) {
            RuleComparisonOperator.GREATER_THAN -> actual > threshold
            RuleComparisonOperator.LESS_THAN -> actual < threshold
            RuleComparisonOperator.BETWEEN -> actual >= threshold
        }
    }

    fun evaluateVolumeSmaRule(stock: IntradayStock, rule: VolumeSmaConditionRule): Boolean {
        val threshold = rule.thresholdVolume
        if (!threshold.isFinite() || threshold < 0.0) return false
        val candles = resolveOhlcCandles(stock, rule.timeframe)
        if (candles.isNotEmpty()) {
            val volSma = computeVolumeSmaAtOffset(
                candles = candles,
                candlesAgo = 0,
                smaPeriod = rule.smaPeriod
            )
            if (volSma != null && volSma.isFinite() && volSma > 0.0) {
                return when (rule.operator) {
                    RuleComparisonOperator.LESS_THAN -> volSma < threshold
                    else -> volSma > threshold
                }
            }
        }
        // Real live TradingView NSE/BSE volume averages fallback when deep OHLC candles are not yet hydrated
        val liveAvgVol = when {
            rule.timeframe == ChartTimeframe.D1 -> when {
                rule.smaPeriod <= 7 -> stock.dailyWeekAvgVolume.toDouble()
                rule.smaPeriod <= 16 -> stock.fifteenDayAvgVolume.toDouble()
                rule.smaPeriod <= 24 -> {
                    val d15 = stock.fifteenDayAvgVolume.toDouble()
                    val d30 = stock.oneMonthAvgVolume.toDouble()
                    when {
                        d15 > 0.0 && d30 > 0.0 -> (d15 + d30) / 2.0
                        d15 > 0.0 -> d15
                        else -> d30
                    }
                }
                else -> stock.oneMonthAvgVolume.toDouble()
            }.takeIf { it > 0.0 } ?: stock.weekAvgVolume.toDouble().takeIf { it > 0.0 } ?: stock.volume.toDouble()
            else -> stock.weekAvgVolume.toDouble().takeIf { it > 0.0 } ?: stock.volume.toDouble()
        }
        if (liveAvgVol <= 0.0) return false
        return when (rule.operator) {
            RuleComparisonOperator.LESS_THAN -> liveAvgVol < threshold
            else -> liveAvgVol > threshold
        }
    }

    fun evaluateConditionInstance(stock: IntradayStock, instance: ScreenerConditionInstance): Boolean {
        if (!instance.enabled) return true
        val inlineMetric = instance.type.inlineUnifiedScoreMetric()
        if (instance.inlineScoreEnabled && (instance.inlineScoreMetricKey != null || inlineMetric != null)) {
            val selectedEntry = com.example.domain.model.ScreenerMetricCatalog.findByKey(instance.inlineScoreMetricKey)
            val passed = if (selectedEntry != null) {
                val resolvedTf = com.example.domain.model.ScreenerMetricCatalog
                    .resolveLegacyTimeframe(instance.inlineScoreMetricKey) ?: selectedEntry.timeframe
                val reading = PriceIndicatorCalculator.computeReading(
                    stock = stock,
                    operand = com.example.domain.model.PriceIndicatorOperand(
                        source = selectedEntry.source,
                        timeframe = resolvedTf,
                        period = selectedEntry.period,
                        candleOffset = 0
                    ),
                    useIncompleteCandle = true
                )
                val value = reading?.current
                if (value == null || !value.isFinite()) {
                    false
                } else {
                    val threshold = instance.inlineScoreThreshold
                    when (instance.inlineScoreOperator) {
                        PriceMaComparisonOperator.GT -> value > threshold
                        PriceMaComparisonOperator.GTE -> value >= threshold
                        PriceMaComparisonOperator.LT -> value < threshold
                        PriceMaComparisonOperator.LTE -> value <= threshold
                        PriceMaComparisonOperator.EQ -> abs(value - threshold) <= 1e-3
                    }
                }
            } else if (inlineMetric != null) {
                evaluateInlineScoreThreshold(
                    stock = stock,
                    metric = inlineMetric,
                    operator = instance.inlineScoreOperator,
                    threshold = instance.inlineScoreThreshold
                )
            } else {
                true
            }
            if (!passed) return false
        }
        return evaluateConditionInstanceRules(stock, instance)
    }

    fun evaluateInlineScoreThreshold(
        stock: IntradayStock,
        metric: UnifiedScoreMetric,
        operator: PriceMaComparisonOperator,
        threshold: Double,
        scoresMap: Map<String, StockScores> = UnifiedScoreEngine.scores.value
    ): Boolean {
        val stockScores = UnifiedScoreEngine.resolve(scoresMap, stock.metadata.symbol)
            ?: UnifiedScoreEngine.resolveOrCompute(stock, scoresMap = scoresMap)
        val rawScore: Double? = when (metric) {
            UnifiedScoreMetric.TOT -> stockScores.totalScore?.toDouble()
            UnifiedScoreMetric.TS -> stockScores.tsScore.toDouble()
            UnifiedScoreMetric.FS -> stockScores.fsScore.toDouble()
            UnifiedScoreMetric.RS -> stockScores.rsScore?.toDouble()
            UnifiedScoreMetric.SS -> stockScores.ssScore?.toDouble()
            UnifiedScoreMetric.MS -> stockScores.msScore?.toDouble()
            UnifiedScoreMetric.MAS -> stockScores.tsScore.toDouble()
        }
        if (rawScore == null || !rawScore.isFinite()) return false
        val clamped = threshold.coerceIn(0.0, 100.0)
        return when (operator) {
            PriceMaComparisonOperator.GT -> rawScore > clamped
            PriceMaComparisonOperator.GTE -> rawScore >= clamped
            PriceMaComparisonOperator.LT -> rawScore < clamped
            PriceMaComparisonOperator.LTE -> rawScore <= clamped
            PriceMaComparisonOperator.EQ -> abs(rawScore - clamped) <= 1e-3
        }
    }

    private fun evaluateConditionInstanceRules(stock: IntradayStock, instance: ScreenerConditionInstance): Boolean {
        val sec = instance.toSectionConfig()
        return when (instance.type) {
            ScreenerConditionType.MARKET_CAP -> evaluateMarketCapGroup(stock, sec)
            ScreenerConditionType.VOLUME -> {
                val activeRelVol = sec.volumeRules.filter { it.enabled }
                val activeVolSma = sec.volumeSmaRules.filter { it.enabled }
                if (activeRelVol.isEmpty() && activeVolSma.isEmpty()) return true
                val relPass = if (activeRelVol.isEmpty()) true else evaluateRuleGroup(
                    clauses = activeRelVol.map { rule -> evaluateVolumeRule(stock, rule) to rule.joinOperator },
                    matchMode = sec.volumeRulesMatchMode,
                    minMatchCount = sec.volumeRulesMinMatchCount
                )
                val smaPass = if (activeVolSma.isEmpty()) true else evaluateRuleGroup(
                    clauses = activeVolSma.map { rule -> evaluateVolumeSmaRule(stock, rule) to rule.joinOperator },
                    matchMode = sec.volumeSmaMatchMode,
                    minMatchCount = sec.volumeSmaMinMatchCount
                )
                relPass && smaPass
            }
            ScreenerConditionType.VOLUME_SMA -> {
                val activeRules = sec.volumeSmaRules.filter { it.enabled }
                evaluateRuleGroup(
                    clauses = activeRules.map { rule -> evaluateVolumeSmaRule(stock, rule) to rule.joinOperator },
                    matchMode = sec.volumeSmaMatchMode,
                    minMatchCount = sec.volumeSmaMinMatchCount
                )
            }
            ScreenerConditionType.TECHNICAL_SCORE -> {
                val activeTsRules = sec.technicalScoreRules.filter { it.enabled }
                if (activeTsRules.isEmpty()) return true
                val tsEvaluations = activeTsRules.map { rule ->
                    val summary = stock.technicalsByTimeframe[rule.timeframe] ?: stock.technicals
                    val passed = when {
                        rule.minScore != null -> when (rule.operator) {
                            RuleComparisonOperator.LESS_THAN -> summary.technicalScore < rule.minScore
                            else -> summary.technicalScore >= rule.minScore
                        }
                        rule.ratings.isNotEmpty() -> summary.technicalRating in rule.ratings
                        else -> true
                    }
                    passed to rule.joinOperator
                }
                evaluateRuleGroup(
                    clauses = tsEvaluations,
                    matchMode = sec.technicalScoreMatchMode,
                    minMatchCount = sec.technicalScoreMinMatchCount
                )
            }
            ScreenerConditionType.FUNDAMENTAL_SCORE -> {
                val activeGrowthRules = sec.fundamentalGrowthRules.filter { it.enabled }
                if (sec.fundamentalTiers.isEmpty() && activeGrowthRules.isEmpty()) return true
                val tierPass = if (sec.fundamentalTiers.isEmpty()) {
                    true
                } else {
                    val fsScore = stock.fundamentalSummary.fundamentalScore
                    val matches = sec.fundamentalTiers.map { tier -> fsScore in tier.minScore..tier.maxScore }
                    if (sec.fundamentalMatchMode != null) {
                        evaluateMatchCount(matches, sec.fundamentalMatchMode, sec.fundamentalMinMatchCount)
                    } else if (sec.fundamentalInnerJoin == ConditionLogic.AND) {
                        matches.all { it }
                    } else {
                        matches.any { it }
                    }
                }
                val growthPass = if (activeGrowthRules.isEmpty()) {
                    true
                } else {
                    evaluateMatchCount(
                        results = activeGrowthRules.map { rule -> evaluateFundamentalGrowthRule(stock, rule) },
                        mode = sec.fundamentalGrowthMatchMode,
                        minMatchCount = sec.fundamentalGrowthMinMatchCount
                    )
                }
                tierPass && growthPass
            }
            ScreenerConditionType.DOWN_52W_HIGH -> {
                val activeRules = sec.downFrom52WHighRules.filter { it.enabled }
                if (activeRules.isNotEmpty()) {
                    evaluateRuleGroup(
                        clauses = activeRules.map { rule -> evaluateWeek52HighRule(stock, rule) to rule.joinOperator },
                        matchMode = sec.downFrom52WHighMatchMode,
                        minMatchCount = sec.downFrom52WHighMinMatchCount
                    )
                } else {
                    val downPct = if (stock.week52High > 0.0) {
                        ((stock.week52High - stock.lastPrice) / stock.week52High) * 100.0
                    } else -stock.downFrom52WHighPercent
                    downPct > 5.0
                }
            }
            ScreenerConditionType.UP_52W_LOW -> {
                val activeRules = sec.upFrom52WLowRules.filter { it.enabled }
                if (activeRules.isNotEmpty()) {
                    evaluateRuleGroup(
                        clauses = activeRules.map { rule -> evaluateWeek52LowRule(stock, rule) to rule.joinOperator },
                        matchMode = sec.upFrom52WLowMatchMode,
                        minMatchCount = sec.upFrom52WLowMinMatchCount
                    )
                } else {
                    val upPct = if (stock.week52Low > 0.0) {
                        ((stock.lastPrice - stock.week52Low) / stock.week52Low) * 100.0
                    } else stock.upFrom52WLowPercent
                    upPct > 15.0
                }
            }
            ScreenerConditionType.PRICE_VS_MA -> {
                val activeRules = sec.priceVsMaRules.filter { it.enabled }
                evaluateRuleGroup(
                    clauses = activeRules.map { rule -> evaluatePriceVsMaRule(stock, rule) to rule.joinOperator },
                    matchMode = sec.priceVsMaMatchMode,
                    minMatchCount = sec.priceVsMaMinMatchCount
                )
            }
            ScreenerConditionType.MA_CROSS -> {
                val activeMaCrossRules = sec.maCrossRules.filter { it.enabled }
                if (activeMaCrossRules.isEmpty()) return true
                val useIncomplete = sec.maCrossIncludeIncomplete
                evaluateRuleGroup(
                    clauses = activeMaCrossRules.map { rule ->
                        evaluateMaCrossRule(stock, rule, useIncompleteCandle = useIncomplete) to rule.joinOperator
                    },
                    matchMode = sec.maCrossMatchMode,
                    minMatchCount = sec.maCrossMinMatchCount
                )
            }
            ScreenerConditionType.PRICE_INDICATORS -> {
                val useIncomplete = sec.priceIndicatorsIncludeIncomplete
                val activePiRules = sec.priceIndicatorRules.filter { it.enabled }
                val activeMaRules = sec.priceVsMaRules.filter { it.enabled }
                val activeH52Rules = sec.downFrom52WHighRules.filter { it.enabled }
                val activeL52Rules = sec.upFrom52WLowRules.filter { it.enabled }
                val activeDynRules = sec.dynamicIndicatorRules.filter { it.enabled }

                val piPass = if (activePiRules.isEmpty()) true else when {
                    sec.priceIndicatorsMatchMode != null -> evaluateMatchCount(
                        results = activePiRules.map { rule ->
                            PriceIndicatorCalculator.evaluateRule(
                                stock = stock,
                                rule = rule,
                                defaultUseIncomplete = useIncomplete
                            )
                        },
                        mode = sec.priceIndicatorsMatchMode,
                        minMatchCount = sec.priceIndicatorsMinMatchCount
                    )
                    else -> evaluateJoinedConditions(
                        activePiRules.map { rule ->
                            PriceIndicatorCalculator.evaluateRule(
                                stock = stock,
                                rule = rule,
                                defaultUseIncomplete = useIncomplete
                            ) to rule.joinOperator
                        }
                    )
                }
                val maPass = if (activeMaRules.isEmpty()) true else evaluateRuleGroup(
                    clauses = activeMaRules.map { rule ->
                        evaluatePriceVsMaRule(stock, rule, useIncompleteCandle = useIncomplete) to rule.joinOperator
                    },
                    matchMode = sec.priceVsMaMatchMode,
                    minMatchCount = sec.priceVsMaMinMatchCount
                )
                val h52Pass = if (activeH52Rules.isEmpty()) true else evaluateRuleGroup(
                    clauses = activeH52Rules.map { rule ->
                        evaluateWeek52HighRule(stock, rule, useIncompleteCandle = useIncomplete) to rule.joinOperator
                    },
                    matchMode = sec.downFrom52WHighMatchMode,
                    minMatchCount = sec.downFrom52WHighMinMatchCount
                )
                val l52Pass = if (activeL52Rules.isEmpty()) true else evaluateRuleGroup(
                    clauses = activeL52Rules.map { rule ->
                        evaluateWeek52LowRule(stock, rule, useIncompleteCandle = useIncomplete) to rule.joinOperator
                    },
                    matchMode = sec.upFrom52WLowMatchMode,
                    minMatchCount = sec.upFrom52WLowMinMatchCount
                )
                val dynPass = if (activeDynRules.isEmpty()) true else evaluateDynamicIndicatorSection(
                    stock = stock,
                    cfg = sec,
                    useIncompleteCandle = useIncomplete
                )
                piPass && maPass && h52Pass && l52Pass && dynPass
            }
            ScreenerConditionType.SHAREHOLDING_QOQ -> evaluateShareholdingPdfCondition(stock, sec)
            ScreenerConditionType.RETURN_PERIODS -> {
                val activeReturnRules = sec.returnPeriodRules.filter { it.enabled }
                if (activeReturnRules.isEmpty()) return true
                evaluateMatchCount(
                    results = activeReturnRules.map { rule -> evaluateReturnPeriodRule(stock, rule) },
                    mode = sec.returnPeriodMatchMode,
                    minMatchCount = sec.returnPeriodMinMatchCount
                )
            }
            ScreenerConditionType.MARGIN_SCORE -> {
                val activeMarginRules = sec.marginScoreRules.filter { it.enabled }
                if (activeMarginRules.isEmpty()) return true
                evaluateMatchCount(
                    results = activeMarginRules.map { rule -> evaluateMarginScoreRule(stock, rule) },
                    mode = sec.marginScoreMatchMode,
                    minMatchCount = sec.marginScoreMinMatchCount
                )
            }
            ScreenerConditionType.UNIFIED_SCORE_GATE -> evaluateUnifiedScoreGate(stock, sec)
            ScreenerConditionType.DYNAMIC_INDICATORS -> evaluateDynamicIndicatorSection(stock, sec)
            ScreenerConditionType.SPECIFIC_ATTRIBUTE -> evaluateSpecificAttributeSection(stock, sec)
        }
    }

    fun evaluateSpecificAttributeSection(
        stock: IntradayStock,
        cfg: ScreenerConditionConfig,
        scoresMap: Map<String, StockScores> = UnifiedScoreEngine.scores.value
    ): Boolean {
        val activeTags = cfg.ssaAttributeTags
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
        if (activeTags.isEmpty()) return true
        val stockTagsLower = StockAttributeEngine.resolveCachedTags(stock.metadata.symbol).orEmpty()
            .mapTo(HashSet()) { it.trim().lowercase(Locale.US) }
        val stockScores = UnifiedScoreEngine.resolve(scoresMap, stock.metadata.symbol)
            ?: UnifiedScoreEngine.resolveOrCompute(stock, scoresMap = scoresMap)
        val oss = stockScores.ossScore ?: stockScores.totalScore
        val matchedCount = activeTags.count { tag ->
            StockAttributeEngine.matchesAttributeTag(tag, oss, stockTagsLower)
        }
        val required = when (cfg.ssaMatchMode) {
            ConditionMatchMode.ALL -> activeTags.size
            ConditionMatchMode.ANY -> 1
            ConditionMatchMode.AT_LEAST_N -> cfg.ssaMinMatchCount.coerceIn(1, activeTags.size)
        }
        return matchedCount >= required
    }

    /**
     * Evaluates a list of [DynamicIndicatorRule]s strictly from cached candles and live
     * [QuoteHub] / [VolumeGainerEngine] / [TechnicalScoreHub] snapshots (0 extra network calls).
     */
    fun evaluateDynamicIndicatorSection(
        stock: IntradayStock,
        cfg: ScreenerConditionConfig,
        useIncompleteCandle: Boolean = true
    ): Boolean {
        val activeRules = cfg.dynamicIndicatorRules.filter { it.enabled }
        if (activeRules.isEmpty()) return true
        val results = activeRules.map { rule ->
            evaluateDynamicIndicatorRule(stock, rule, useIncompleteCandle = useIncompleteCandle)
        }
        return evaluateMatchCount(
            results = results,
            mode = cfg.dynamicIndicatorsMatchMode,
            minMatchCount = cfg.dynamicIndicatorsMinMatchCount.coerceIn(1, activeRules.size)
        )
    }

    fun evaluateDynamicIndicatorRule(
        stock: IntradayStock,
        rule: DynamicIndicatorRule,
        useIncompleteCandle: Boolean = true
    ): Boolean {
        if (!rule.enabled) return true
        val symbol = stock.metadata.symbol
        val live = QuoteHub.resolveLiveSnapshot(QuoteHub.sharedLiveQuotes.value, symbol)
        val closedCandles = if (!useIncompleteCandle && rule.metric.supportsTimeframe) {
            PriceIndicatorCalculator.candlesForTimeframe(
                stock = stock,
                timeframe = rule.timeframe.toPriceIndicatorTimeframe(),
                useIncompleteCandle = false
            )
        } else {
            emptyList()
        }
        val evalPrice = if (useIncompleteCandle) {
            live?.ltp?.takeIf { it.isFinite() && it > 0.0 }
                ?: stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: return false
        } else {
            closedCandles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
                ?: stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: return false
        }
        val liveChangePct = live?.changePct?.takeIf { it.isFinite() }
            ?: stock.changePercent.takeIf { it.isFinite() }

        return when (rule.metric) {
            DynamicIndicatorMetric.PREV_DAY_OHLC4 -> {
                val prevOhlc4 = resolvePrevDayOhlc4(stock) ?: return false
                prevOhlc4 > 0.0 && evalPrice > prevOhlc4
            }
            DynamicIndicatorMetric.MAX_DIST_EMA20 -> {
                val tf = rule.timeframe
                val ema20 = if (useIncompleteCandle) {
                    resolveEmaValue(stock, tf, 20, evalPrice)
                } else {
                    closedCandles.takeIf { it.size >= 20 }?.let {
                        computeCloseMovingAverageAt(it, MovingAverageType.EMA, 20, it.lastIndex)
                    } ?: resolveEmaValue(stock, tf, 20, evalPrice)
                } ?: return false
                if (!ema20.isFinite() || ema20 <= 0.0) return false
                val maxPct = rule.maxValue?.takeIf { it.isFinite() }
                    ?: if (tf.isIntraday) 3.0 else 6.0
                val distPct = ((evalPrice - ema20) / ema20) * 100.0
                distPct <= maxPct
            }
            DynamicIndicatorMetric.CHANGE_1D_RANGE -> {
                val chg = liveChangePct ?: return false
                val minOk = rule.minValue?.takeIf { it.isFinite() }?.let { chg >= it } ?: true
                val maxOk = rule.maxValue?.takeIf { it.isFinite() }?.let { chg <= it } ?: true
                minOk && maxOk
            }
            DynamicIndicatorMetric.RSI_14_RANGE -> {
                val rsi = if (!useIncompleteCandle && closedCandles.size >= 15) {
                    TechnicalIndicators.computeRsi(closedCandles.map { it.close }, 14).takeIf { it.isFinite() }
                } else {
                    resolveRsi14(stock, rule.timeframe)
                } ?: return false
                if (!rsi.isFinite()) return false
                val minOk = rule.minValue?.takeIf { it.isFinite() }?.let { rsi >= it } ?: true
                val maxOk = rule.maxValue?.takeIf { it.isFinite() }?.let { rsi <= it } ?: true
                minOk && maxOk
            }
            DynamicIndicatorMetric.LTP_ABOVE_VWAP -> {
                // Auto-skip intraday VWAP on Daily+ BTST timeframes
                if (!rule.timeframe.isIntraday) return true
                val vwap = if (!useIncompleteCandle && closedCandles.isNotEmpty()) {
                    val lastDay = istEpochDayKey(closedCandles.last().timestampSec * 1000L)
                    val session = if (rule.timeframe.isIntraday && lastDay > 0L) {
                        closedCandles.filter { istEpochDayKey(it.timestampSec * 1000L) == lastDay }.ifEmpty { closedCandles }
                    } else closedCandles
                    TechnicalIndicators.computeVwapSeries(session).lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                } else {
                    resolveSessionVwap(stock, rule.timeframe)
                } ?: return false
                vwap.isFinite() && vwap > 0.0 && evalPrice > vwap
            }
            DynamicIndicatorMetric.BREAKOUT_N_HIGH -> {
                val lookbackN = rule.period.coerceIn(2, 250)
                val candles = if (useIncompleteCandle) {
                    resolveOhlcCandles(stock, rule.timeframe)
                } else {
                    closedCandles.ifEmpty { resolveOhlcCandles(stock, rule.timeframe) }
                }
                if (candles.size < 2) return false
                val priorBars = candles.dropLast(1).takeLast(lookbackN)
                if (priorBars.isEmpty()) return false
                var highestHigh = Double.NEGATIVE_INFINITY
                for (bar in priorBars) {
                    if (bar.high.isFinite() && bar.high > highestHigh) highestHigh = bar.high
                }
                highestHigh.isFinite() && highestHigh > 0.0 && evalPrice > highestHigh
            }
            DynamicIndicatorMetric.VG_PCT_MIN -> {
                val vgPct = live?.vgPct?.takeIf { it.isFinite() }
                    ?: VolumeGainerEngine.getResult(symbol)?.prevChangePct?.takeIf { it.isFinite() }
                    ?: stock.volumeVsWeekAvgPercent.takeIf { it.isFinite() }
                    ?: return false
                val minVg = rule.minValue?.takeIf { it.isFinite() } ?: 0.0
                vgPct >= minVg
            }
            DynamicIndicatorMetric.TS_MIN -> {
                val tfScore = TechnicalScoreHub.getScore(symbol, rule.timeframe.label)?.score
                    ?: stock.technicalsByTimeframe[rule.timeframe]?.technicalScore
                    ?: live?.tsScore
                    ?: stock.technicals.technicalScore
                val minTs = rule.minValue?.takeIf { it.isFinite() } ?: 65.0
                tfScore.toDouble() >= minTs
            }
            DynamicIndicatorMetric.CLOSE_GT_EMA -> {
                val period = rule.emaPeriod.coerceIn(2, 200)
                val ema = if (!useIncompleteCandle && closedCandles.size >= period) {
                    computeCloseMovingAverageAt(closedCandles, MovingAverageType.EMA, period, closedCandles.lastIndex)
                } else {
                    resolveEmaValue(stock, rule.timeframe, period, evalPrice)
                } ?: return false
                ema.isFinite() && ema > 0.0 && evalPrice > ema
            }
            DynamicIndicatorMetric.EMA_CROSS -> {
                val fast = rule.emaPeriod.coerceIn(2, 200)
                val slow = rule.compareEmaPeriod.coerceIn(2, 200)
                val emaRule = MaCrossConditionRule(
                    id = rule.id,
                    timeframe = rule.timeframe,
                    maType = MovingAverageType.EMA,
                    leftMaType = MovingAverageType.EMA,
                    leftPeriod = fast,
                    rightMaType = MovingAverageType.EMA,
                    rightPeriod = slow,
                    operator = RuleComparisonOperator.GREATER_THAN,
                    enabled = true
                )
                evaluateMaCrossRule(stock, emaRule, useIncompleteCandle = useIncompleteCandle)
            }
            DynamicIndicatorMetric.GREEN_CANDLE -> {
                val candle = resolveRuleCandle(
                    stock = stock,
                    timeframe = rule.timeframe,
                    useIncompleteCandle = useIncompleteCandle,
                    liveLtp = live?.ltp,
                    preloadedClosed = closedCandles
                ) ?: return false
                candle.open.isFinite() && candle.open > 0.0 &&
                    candle.close.isFinite() && candle.close > candle.open
            }
            DynamicIndicatorMetric.CLOSE_NEAR_HIGH -> {
                val candle = resolveRuleCandle(
                    stock = stock,
                    timeframe = rule.timeframe,
                    useIncompleteCandle = useIncompleteCandle,
                    liveLtp = live?.ltp,
                    preloadedClosed = closedCandles
                ) ?: return false
                val range = candle.high - candle.low
                if (!range.isFinite() || range <= 1e-9) return false
                val thresholdPct = (rule.minValue?.takeIf { it.isFinite() } ?: 75.0).coerceIn(1.0, 100.0)
                val maxTopWickRatio = 1.0 - (thresholdPct / 100.0)
                val minClose = candle.low + (1.0 - maxTopWickRatio) * range
                candle.close.isFinite() && candle.close >= minClose - 1e-9
            }
        }
    }

    private fun resolveRuleCandle(
        stock: IntradayStock,
        timeframe: ChartTimeframe,
        useIncompleteCandle: Boolean,
        liveLtp: Double?,
        preloadedClosed: List<OhlcCandle>
    ): OhlcCandle? {
        val last = if (!useIncompleteCandle && preloadedClosed.isNotEmpty()) {
            preloadedClosed.lastOrNull()
        } else {
            PriceIndicatorCalculator.candlesForTimeframe(
                stock = stock,
                timeframe = timeframe.toPriceIndicatorTimeframe(),
                useIncompleteCandle = useIncompleteCandle
            ).lastOrNull()
        }
        if (last != null &&
            last.open.isFinite() && last.open > 0.0 &&
            last.high.isFinite() && last.high > 0.0 &&
            last.low.isFinite() && last.low > 0.0 &&
            last.close.isFinite() && last.close > 0.0
        ) {
            return last
        }
        if (useIncompleteCandle && timeframe == ChartTimeframe.D1) {
            val price = liveLtp?.takeIf { it.isFinite() && it > 0.0 }
                ?: stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: return null
            val open = stock.openPrice.takeIf { it.isFinite() && it > 0.0 } ?: return null
            val high = maxOf(stock.dayHigh.takeIf { it.isFinite() && it > 0.0 } ?: price, price, open)
            val low = minOf(stock.dayLow.takeIf { it.isFinite() && it > 0.0 } ?: price, price, open)
            return OhlcCandle(
                timestampSec = stock.exchangeTimestampMillis / 1000L,
                open = open,
                high = high,
                low = low,
                close = price,
                volume = stock.volume
            )
        }
        return null
    }

    private fun resolveEmaValue(
        stock: IntradayStock,
        timeframe: ChartTimeframe,
        period: Int,
        livePrice: Double
    ): Double? {
        TechnicalScoreHub.getEmaValue(stock.metadata.symbol, timeframe, period)
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?.let { return it }
        val candles = resolveOhlcCandles(stock, timeframe)
        if (candles.isNotEmpty()) {
            MultiTimeframeTechnicalCalculator.computeLatestEmaValue(
                rawCandles = candles,
                period = period,
                livePrice = livePrice
            )?.takeIf { it.isFinite() && it > 0.0 }?.let { return it }
        }
        if (timeframe == ChartTimeframe.D1) {
            return when (period) {
                20 -> stock.technicals.ema20Series.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                50 -> stock.technicals.ema50Series.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                else -> null
            }
        }
        return null
    }

    private fun resolveRsi14(stock: IntradayStock, timeframe: ChartTimeframe): Double? {
        val candles = resolveOhlcCandles(stock, timeframe)
        if (candles.size >= 15) {
            val rsi = TechnicalIndicators.computeRsi(candles.map { it.close }, 14)
            if (rsi.isFinite()) return rsi
        }
        stock.technicalsByTimeframe[timeframe]?.rsi14?.takeIf { it.isFinite() }?.let { return it }
        return stock.technicals.rsi14.takeIf { it.isFinite() }
    }

    private fun resolveSessionVwap(stock: IntradayStock, timeframe: ChartTimeframe): Double? {
        val candles = resolveOhlcCandles(stock, timeframe)
        if (candles.isNotEmpty()) {
            val lastDay = istEpochDayKey(candles.last().timestampSec * 1000L)
            val session = if (timeframe.isIntraday && lastDay > 0L) {
                candles.filter { istEpochDayKey(it.timestampSec * 1000L) == lastDay }.ifEmpty { candles }
            } else {
                candles
            }
            val vwap = TechnicalIndicators.computeVwapSeries(session).lastOrNull()
            if (vwap != null && vwap.isFinite() && vwap > 0.0) return vwap
        }
        stock.technicalsByTimeframe[timeframe]?.vwap?.takeIf { it.isFinite() && it > 0.0 }?.let { return it }
        return stock.technicals.vwap.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun resolvePrevDayOhlc4(stock: IntradayStock): Double? {
        val todayKey = istEpochDayKey(System.currentTimeMillis())
        val daily = resolveOhlcCandles(stock, ChartTimeframe.D1)
        if (daily.isNotEmpty()) {
            val prevDaily = daily.lastOrNull { bar ->
                val dayKey = istEpochDayKey(bar.timestampSec * 1000L)
                dayKey > 0L && dayKey < todayKey
            } ?: if (daily.size >= 2) daily[daily.lastIndex - 1] else null
            if (prevDaily != null &&
                prevDaily.open.isFinite() && prevDaily.high.isFinite() &&
                prevDaily.low.isFinite() && prevDaily.close.isFinite() &&
                prevDaily.close > 0.0
            ) {
                return (prevDaily.open + prevDaily.high + prevDaily.low + prevDaily.close) / 4.0
            }
        }
        val intradayCandidates = listOf(ChartTimeframe.M15, ChartTimeframe.M5, ChartTimeframe.M30, ChartTimeframe.H1)
        for (tf in intradayCandidates) {
            val bars = resolveOhlcCandles(stock, tf)
            if (bars.isEmpty()) continue
            val prevDayKey = bars.asSequence()
                .map { istEpochDayKey(it.timestampSec * 1000L) }
                .filter { it > 0L && it < todayKey }
                .maxOrNull() ?: continue
            val prevBars = bars.filter { istEpochDayKey(it.timestampSec * 1000L) == prevDayKey }
            if (prevBars.isEmpty()) continue
            val o = prevBars.first().open
            val h = prevBars.maxOf { it.high }
            val l = prevBars.minOf { it.low }
            val c = prevBars.last().close
            if (o.isFinite() && h.isFinite() && l.isFinite() && c.isFinite() && c > 0.0) {
                return (o + h + l + c) / 4.0
            }
        }
        return null
    }

    private fun istEpochDayKey(timestampMillis: Long): Long {
        if (timestampMillis <= 0L) return 0L
        val istOffsetMs = 19_800_000L // UTC +05:30
        return (timestampMillis + istOffsetMs) / 86_400_000L
    }

    /**
     * Evaluates the optional "Match Any N of 5" Unified Scores Gate strictly from the
     * precomputed in-memory [UnifiedScoreEngine] snapshot (zero network calls).
     * Null / unavailable scores do not count as a pass and never crash or prematurely
     * eliminate a stock whose remaining enabled scores meet `requiredN`.
     */
    fun evaluateUnifiedScoreGate(
        stock: IntradayStock,
        cfg: ScreenerConditionConfig,
        scoresMap: Map<String, StockScores> = UnifiedScoreEngine.scores.value
    ): Boolean {
        val activeRules = cfg.unifiedScoreGateRules
            .distinctBy { it.metric }
            .filter { it.enabled }
        val activeTags = cfg.unifiedScoreGateAttributeTags
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
        val totalEnabled = activeRules.size + activeTags.size
        if (totalEnabled == 0) return true

        val stockScores = UnifiedScoreEngine.resolve(scoresMap, stock.metadata.symbol)
            ?: UnifiedScoreEngine.resolveOrCompute(stock, scoresMap = scoresMap)
        var passedCount = 0
        for (rule in activeRules) {
            val rawScore: Double? = when (rule.metric) {
                UnifiedScoreMetric.TOT -> stockScores.totalScore?.toDouble()
                UnifiedScoreMetric.TS -> stockScores.tsScore.toDouble()
                UnifiedScoreMetric.FS -> stockScores.fsScore.toDouble()
                UnifiedScoreMetric.RS -> stockScores.rsScore?.toDouble()
                UnifiedScoreMetric.SS -> stockScores.ssScore?.toDouble()
                UnifiedScoreMetric.MS -> stockScores.msScore?.toDouble()
                UnifiedScoreMetric.MAS -> stockScores.tsScore.toDouble()
            }
            if (rawScore == null || !rawScore.isFinite()) continue
            val threshold = rule.threshold.coerceIn(0.0, 100.0)
            val matched = when (rule.operator) {
                PriceMaComparisonOperator.GT -> rawScore > threshold
                PriceMaComparisonOperator.GTE -> rawScore >= threshold
                PriceMaComparisonOperator.LT -> rawScore < threshold
                PriceMaComparisonOperator.LTE -> rawScore <= threshold
                PriceMaComparisonOperator.EQ -> abs(rawScore - threshold) <= 1e-3
            }
            if (matched) passedCount++
        }

        if (activeTags.isNotEmpty()) {
            val stockTags = StockAttributeEngine.resolveCachedTags(stock.metadata.symbol).orEmpty()
                .mapTo(HashSet()) { it.trim().lowercase(Locale.US) }
            if (stockTags.isNotEmpty()) {
                for (tag in activeTags) {
                    if (tag.lowercase(Locale.US) in stockTags) {
                        passedCount++
                    }
                }
            }
        }

        val requiredN = when (cfg.unifiedScoreGateMatchMode) {
            ConditionMatchMode.ALL -> totalEnabled
            ConditionMatchMode.ANY -> 1
            ConditionMatchMode.AT_LEAST_N -> cfg.unifiedScoreGateMinMatchCount.coerceIn(1, totalEnabled)
        }
        return passedCount >= requiredN
    }

    /**
     * Evaluates Chartink-style nested Filter Groups (Sub-Screeners):
     * - Respects per-group `enabled` toggle (disabled groups are skipped cleanly).
     * - Supports `ConditionLogic.AND` (all enabled groups must pass) and `ConditionLogic.OR`
     *   (stock passes if ANY enabled group matches).
     * - Each group independently evaluates ALL / ANY / AT_LEAST_N over its enabled child conditions.
     */
    fun evaluateFilterGroups(
        stock: IntradayStock,
        groups: List<ScreenerFilterGroup>,
        joinMode: ConditionLogic = ConditionLogic.AND
    ): Boolean {
        val activeGroups = groups.filter { g -> g.enabled && g.conditions.any { it.enabled } }
        if (activeGroups.isEmpty()) return true
        return if (joinMode == ConditionLogic.OR) {
            activeGroups.any { group -> evaluateSingleFilterGroup(stock, group) }
        } else {
            activeGroups.all { group -> evaluateSingleFilterGroup(stock, group) }
        }
    }

    private fun evaluateSingleFilterGroup(
        stock: IntradayStock,
        group: ScreenerFilterGroup
    ): Boolean {
        val activeConditions = group.conditions.filter { it.enabled }
        if (activeConditions.isEmpty()) return true
        val results = activeConditions.map { inst -> evaluateConditionInstance(stock, inst) }
        return evaluateMatchCount(
            results = results,
            mode = group.matchMode,
            minMatchCount = group.minPassN.coerceIn(1, activeConditions.size)
        )
    }

    /**
     * Returns the display titles of all enabled sub-screener groups that matched [stock].
     * Used to badge matching rows inside Screener, Cards, Table, Heatmap, and New Stocks Watchlist.
     */
    fun matchedFilterGroupTitles(
        stock: IntradayStock,
        cfg: ScreenerConditionConfig
    ): List<String> {
        val root = cfg.rootNode
        if (root != null) {
            val subGroups = root.children.filterIsInstance<com.example.domain.model.ScreenerNode.Group>()
                .withIndex()
                .filter { (_, g) -> g.isActive && g.children.isNotEmpty() }
            if (subGroups.isEmpty()) return emptyList()
            val matched = ArrayList<String>(subGroups.size)
            for ((idx, sub) in subGroups) {
                val passed = runCatching {
                    ScreenerAstEngine.evaluate(
                        node = sub,
                        snapshot = stock,
                        liveCandleMode = cfg.priceIndicatorsIncludeIncomplete
                    )
                }.getOrNull()
                if (passed == true) {
                    val label = sub.label.trim()
                    val badge = if (sub.id == DYNAMIC_SETUPS_BTST_GROUP_ID ||
                        label.equals("Intraday / BTST Buying", ignoreCase = true)
                    ) {
                        "BTST"
                    } else {
                        label.ifBlank { "Group ${idx + 1}" }
                    }
                    matched.add(badge)
                } else if (passed == false && root.matchMode == com.example.domain.model.AstMatchMode.ALL) {
                    return emptyList()
                }
            }
            return matched
        }
        if (cfg.filterGroups.isEmpty()) return emptyList()
        val activeGroups = cfg.filterGroups.withIndex()
            .filter { (_, g) -> g.enabled && g.conditions.any { it.enabled } }
        if (activeGroups.isEmpty()) return emptyList()
        val matched = ArrayList<String>(activeGroups.size)
        for ((idx, group) in activeGroups) {
            val passed = runCatching { evaluateSingleFilterGroup(stock, group) }.getOrDefault(false)
            if (passed) {
                matched.add(resolveGroupDisplayBadge(group, idx))
            } else if (cfg.groupJoinMode == ConditionLogic.AND) {
                return emptyList()
            }
        }
        return matched
    }

    private fun resolveGroupDisplayBadge(group: ScreenerFilterGroup, index: Int): String {
        val rawTitle = group.title.trim()
        val isBtstGroup = group.groupId == DYNAMIC_SETUPS_BTST_GROUP_ID ||
            rawTitle.equals("Intraday / BTST Buying", ignoreCase = true)
        if (isBtstGroup) {
            val activeTfRules = group.conditions
                .filter { it.enabled }
                .flatMap { it.dynamicIndicatorRules.orEmpty() }
                .filter { it.enabled && it.metric.supportsTimeframe }
            val usesDailyOrHigher = activeTfRules.any { !it.timeframe.isIntraday }
            return if (usesDailyOrHigher) "BTST" else "Agg Buy"
        }
        return rawTitle.ifBlank { "Group ${index + 1}" }
    }

    /**
     * Computes a compact `symbol -> matched sub-screener group titles` map for [stocks].
     * Only populates entries when the screener has 2+ active groups (or explicitly named OR groups).
     */
    fun computeMatchedGroupsBySymbol(
        stocks: List<IntradayStock>,
        cfg: ScreenerConditionConfig
    ): Map<String, List<String>> {
        if (!cfg.isCustomized || cfg.filterGroups.isEmpty() || stocks.isEmpty()) return emptyMap()
        val activeGroups = cfg.filterGroups.filter { g -> g.enabled && g.conditions.any { it.enabled } }
        if (activeGroups.size < 2 && cfg.groupJoinMode != ConditionLogic.OR) return emptyMap()
        val map = HashMap<String, List<String>>(stocks.size)
        for (stock in stocks) {
            val titles = matchedFilterGroupTitles(stock, cfg)
            if (titles.isNotEmpty()) {
                map[stock.metadata.symbol] = titles
            }
        }
        return map
    }

    fun evaluateConditionConfig(stock: IntradayStock, cfg: ScreenerConditionConfig): Boolean {
        val root = cfg.rootNode
        if (root != null) {
            return runCatching {
                ScreenerAstEngine.evaluate(
                    node = root,
                    snapshot = stock,
                    liveCandleMode = cfg.priceIndicatorsIncludeIncomplete
                )
            }.getOrDefault(false) ?: true
        }
        if (cfg.filterGroups.isNotEmpty()) {
            return evaluateFilterGroups(stock, cfg.filterGroups, cfg.groupJoinMode)
        }
        val topLevel = buildList<Pair<Boolean, ConditionLogic>> {
            if (cfg.marketCapEnabled) {
                add(evaluateMarketCapGroup(stock, cfg) to cfg.marketCapJoin)
            }

            if (cfg.volumeEnabled) {
                val activeRules = cfg.volumeRules.filter { it.enabled }
                val volMatch = evaluateRuleGroup(
                    clauses = activeRules.map { rule -> evaluateVolumeRule(stock, rule) to rule.joinOperator },
                    matchMode = cfg.volumeRulesMatchMode,
                    minMatchCount = cfg.volumeRulesMinMatchCount
                )
                add(volMatch to cfg.volumeJoin)
            }

            if (cfg.volumeSmaEnabled) {
                val activeRules = cfg.volumeSmaRules.filter { it.enabled }
                val volSmaMatch = evaluateRuleGroup(
                    clauses = activeRules.map { rule -> evaluateVolumeSmaRule(stock, rule) to rule.joinOperator },
                    matchMode = cfg.volumeSmaMatchMode,
                    minMatchCount = cfg.volumeSmaMinMatchCount
                )
                add(volSmaMatch to cfg.volumeSmaJoin)
            }

            val activeTsRules = cfg.technicalScoreRules.filter { it.enabled }
            if (cfg.technicalScoreEnabled && activeTsRules.isNotEmpty()) {
                val tsEvaluations = activeTsRules.map { rule ->
                    val summary = stock.technicalsByTimeframe[rule.timeframe] ?: stock.technicals
                    val passed = when {
                        rule.minScore != null -> when (rule.operator) {
                            RuleComparisonOperator.LESS_THAN -> summary.technicalScore < rule.minScore
                            else -> summary.technicalScore >= rule.minScore
                        }
                        rule.ratings.isNotEmpty() -> summary.technicalRating in rule.ratings
                        else -> true
                    }
                    passed to rule.joinOperator
                }
                val tsMatch = evaluateRuleGroup(
                    clauses = tsEvaluations,
                    matchMode = cfg.technicalScoreMatchMode,
                    minMatchCount = cfg.technicalScoreMinMatchCount
                )
                add(tsMatch to cfg.technicalScoreJoin)
            }

            val activeGrowthRules = cfg.fundamentalGrowthRules.filter { it.enabled }
            if (cfg.fundamentalScoreEnabled && (cfg.fundamentalTiers.isNotEmpty() || activeGrowthRules.isNotEmpty())) {
                val tierPass = if (cfg.fundamentalTiers.isEmpty()) {
                    true
                } else {
                    val fsScore = stock.fundamentalSummary.fundamentalScore
                    val matches = cfg.fundamentalTiers.map { tier -> fsScore in tier.minScore..tier.maxScore }
                    if (cfg.fundamentalMatchMode != null) {
                        evaluateMatchCount(matches, cfg.fundamentalMatchMode, cfg.fundamentalMinMatchCount)
                    } else if (cfg.fundamentalInnerJoin == ConditionLogic.AND) {
                        matches.all { it }
                    } else {
                        matches.any { it }
                    }
                }
                val growthPass = if (activeGrowthRules.isEmpty()) {
                    true
                } else {
                    val growthResults = activeGrowthRules.map { rule ->
                        evaluateFundamentalGrowthRule(stock, rule)
                    }
                    evaluateMatchCount(
                        results = growthResults,
                        mode = cfg.fundamentalGrowthMatchMode,
                        minMatchCount = cfg.fundamentalGrowthMinMatchCount
                    )
                }
                add((tierPass && growthPass) to cfg.fundamentalScoreJoin)
            }

            if (cfg.downFrom52WHighEnabled) {
                val activeRules = cfg.downFrom52WHighRules.filter { it.enabled }
                val highMatch = if (activeRules.isNotEmpty()) {
                    evaluateRuleGroup(
                        clauses = activeRules.map { rule -> evaluateWeek52HighRule(stock, rule) to rule.joinOperator },
                        matchMode = cfg.downFrom52WHighMatchMode,
                        minMatchCount = cfg.downFrom52WHighMinMatchCount
                    )
                } else {
                    val price = stock.candlesByTimeframe[cfg.downFrom52WHighTimeframe]?.lastOrNull()?.close
                        ?: stock.lastPrice
                    val downPct = if (stock.week52High > 0.0) {
                        ((stock.week52High - price) / stock.week52High) * 100.0
                    } else {
                        -stock.downFrom52WHighPercent
                    }
                    downPct > 5.0
                }
                add(highMatch to cfg.downFrom52WHighJoin)
            }

            if (cfg.upFrom52WLowEnabled) {
                val activeRules = cfg.upFrom52WLowRules.filter { it.enabled }
                val lowMatch = if (activeRules.isNotEmpty()) {
                    evaluateRuleGroup(
                        clauses = activeRules.map { rule -> evaluateWeek52LowRule(stock, rule) to rule.joinOperator },
                        matchMode = cfg.upFrom52WLowMatchMode,
                        minMatchCount = cfg.upFrom52WLowMinMatchCount
                    )
                } else {
                    val price = stock.candlesByTimeframe[cfg.upFrom52WLowTimeframe]?.lastOrNull()?.close
                        ?: stock.lastPrice
                    val upPct = if (stock.week52Low > 0.0) {
                        ((price - stock.week52Low) / stock.week52Low) * 100.0
                    } else {
                        stock.upFrom52WLowPercent
                    }
                    upPct > 15.0
                }
                add(lowMatch to cfg.upFrom52WLowJoin)
            }

            if (cfg.priceVsMaEnabled) {
                val activeRules = cfg.priceVsMaRules.filter { it.enabled }
                val pmaMatch = evaluateRuleGroup(
                    clauses = activeRules.map { rule -> evaluatePriceVsMaRule(stock, rule) to rule.joinOperator },
                    matchMode = cfg.priceVsMaMatchMode,
                    minMatchCount = cfg.priceVsMaMinMatchCount
                )
                add(pmaMatch to cfg.priceVsMaJoin)
            }

            val activeMaCrossRules = cfg.maCrossRules.filter { it.enabled }
            if (cfg.maCrossEnabled && activeMaCrossRules.isNotEmpty()) {
                val macEvaluations = activeMaCrossRules.map { rule ->
                    evaluateMaCrossRule(stock, rule) to rule.joinOperator
                }
                val macMatch = evaluateRuleGroup(
                    clauses = macEvaluations,
                    matchMode = cfg.maCrossMatchMode,
                    minMatchCount = cfg.maCrossMinMatchCount
                )
                add(macMatch to cfg.maCrossJoin)
            }

            if (cfg.priceRangeEnabled) {
                val bracketsOk = cfg.priceRanges.isEmpty() ||
                    cfg.priceRanges.any { matchesPriceRange(stock.lastPrice, it) }
                val minOk = cfg.priceRangeMin == null || stock.lastPrice >= cfg.priceRangeMin
                val maxOk = cfg.priceRangeMax == null || stock.lastPrice <= cfg.priceRangeMax
                add((bracketsOk && minOk && maxOk) to cfg.priceRangeJoin)
            }

            if (cfg.sectorEnabled) {
                val sectorOk = cfg.sectors.isEmpty() || stock.metadata.sector in cfg.sectors
                add(sectorOk to cfg.sectorJoin)
            }

            if (cfg.rsiEnabled) {
                val tech = stock.technicalsByTimeframe[cfg.rsiTimeframe] ?: stock.technicals
                val rsiOk = cfg.rsiZones.isEmpty() || cfg.rsiZones.any { matchesRsiZone(tech.rsi14, it) }
                add(rsiOk to cfg.rsiJoin)
            }

            if (cfg.macdEnabled) {
                val tech = stock.technicalsByTimeframe[cfg.macdTimeframe] ?: stock.technicals
                val macdOk = cfg.macdFilters.isEmpty() || cfg.macdFilters.any { matchesMacdFilter(tech.isMacdBullish, it) }
                add(macdOk to cfg.macdJoin)
            }

            if (cfg.changePercentEnabled) {
                val chgOk = cfg.changeFilters.isEmpty() || cfg.changeFilters.any { matchesChangeFilter(stock.changePercent, it) }
                add(chgOk to cfg.changePercentJoin)
            }

            if (cfg.priceIndicatorsEnabled) {
                val activeRules = cfg.priceIndicatorRules.filter { it.enabled }
                val priceIndMatch = when {
                    activeRules.isEmpty() -> true
                    cfg.priceIndicatorsMatchMode != null -> evaluateMatchCount(
                        results = activeRules.map { rule ->
                            PriceIndicatorCalculator.evaluateRule(
                                stock = stock,
                                rule = rule,
                                defaultUseIncomplete = cfg.priceIndicatorsIncludeIncomplete
                            )
                        },
                        mode = cfg.priceIndicatorsMatchMode,
                        minMatchCount = cfg.priceIndicatorsMinMatchCount
                    )
                    else -> evaluateJoinedConditions(
                        activeRules.map { rule ->
                            PriceIndicatorCalculator.evaluateRule(
                                stock = stock,
                                rule = rule,
                                defaultUseIncomplete = cfg.priceIndicatorsIncludeIncomplete
                            ) to rule.joinOperator
                        }
                    )
                }
                add(priceIndMatch to cfg.priceIndicatorsJoin)
            }

            if (cfg.shareholdingPdfEnabled) {
                add(evaluateShareholdingPdfCondition(stock, cfg) to cfg.shareholdingPdfJoin)
            }

            val activeReturnRules = cfg.returnPeriodRules.filter { it.enabled }
            if (cfg.returnPeriodEnabled && activeReturnRules.isNotEmpty()) {
                val returnResults = activeReturnRules.map { rule ->
                    evaluateReturnPeriodRule(stock, rule)
                }
                val returnMatch = evaluateMatchCount(
                    results = returnResults,
                    mode = cfg.returnPeriodMatchMode,
                    minMatchCount = cfg.returnPeriodMinMatchCount
                )
                add(returnMatch to cfg.returnPeriodJoin)
            }

            val activeMarginRules = cfg.marginScoreRules.filter { it.enabled }
            if (cfg.marginScoreEnabled && activeMarginRules.isNotEmpty()) {
                val marginResults = activeMarginRules.map { rule ->
                    evaluateMarginScoreRule(stock, rule)
                }
                val marginMatch = evaluateMatchCount(
                    results = marginResults,
                    mode = cfg.marginScoreMatchMode,
                    minMatchCount = cfg.marginScoreMinMatchCount
                )
                add(marginMatch to cfg.marginScoreJoin)
            }

            if (cfg.unifiedScoreGateEnabled) {
                add(evaluateUnifiedScoreGate(stock, cfg) to cfg.unifiedScoreGateJoin)
            }

            if (cfg.dynamicIndicatorsEnabled) {
                add(evaluateDynamicIndicatorSection(stock, cfg) to cfg.dynamicIndicatorsJoin)
            }
        }

        if (topLevel.isEmpty()) return true
        return when (cfg.overallMatchMode) {
            ConditionMatchMode.ALL -> evaluateJoinedConditions(topLevel)
            ConditionMatchMode.ANY -> topLevel.any { it.first }
            ConditionMatchMode.AT_LEAST_N -> {
                evaluateMatchCount(
                    results = topLevel.map { it.first },
                    mode = ConditionMatchMode.AT_LEAST_N,
                    minMatchCount = cfg.overallMinMatchCount
                )
            }
        }
    }

    /**
     * Evaluates all scanner-instant criteria (Tab, Market Cap, Technical Score, Fundamental Score,
     * 52W High/Low, and scanner-backed Daily Volume / Price-vs-MA / MA-Cross checks when Match ALL
     * is active) WITHOUT rejecting stocks purely because deep OHLC candles have not yet hydrated.
     * Used by the Grow screener hydration pipeline so mid/small-cap stocks matching Market Cap and
     * technical criteria are hydrated FIRST instead of wasting hydration slots on non-matching mega-caps.
     */
    fun matchesFastPreFilter(stock: IntradayStock, c: ScreenerCriteria): Boolean {
        val tabOk = when (c.screenerTab) {
            GrowwScreenerTab.INTRADAY -> true
            GrowwScreenerTab.MOST_BOUGHT -> isMostBoughtStock(stock)
            GrowwScreenerTab.MTF_MOST_TRADED -> isMtfTradedStock(stock)
            GrowwScreenerTab.VOLUME_SHOCKERS ->
                stock.volumeVsWeekAvgPercent > 0.0 || stock.technicals.volumeRatio >= 1.05
        }
        if (!tabOk) return false

        val cfg = c.conditionConfig
        if (!cfg.isCustomized) {
            return c.marketCapMin == MarketCapMinFilter.ALL ||
                stock.metadata.marketCapCr > c.marketCapMin.minCrores
        }

        val rootAst = cfg.rootNode
        if (rootAst != null) {
            if (!rootAst.isActive || rootAst.matchMode != com.example.domain.model.AstMatchMode.ALL) return true
            for (child in rootAst.children) {
                if (!child.isActive) continue
                if (child is com.example.domain.model.ScreenerNode.Rule) {
                    val inst = child.legacyInstance
                    if (inst != null) {
                        when (inst.type) {
                            ScreenerConditionType.MARKET_CAP,
                            ScreenerConditionType.FUNDAMENTAL_SCORE,
                            ScreenerConditionType.TECHNICAL_SCORE,
                            ScreenerConditionType.MARGIN_SCORE -> {
                                val pass = runCatching {
                                    evaluateConditionInstance(stock, inst.copy(enabled = true))
                                }.getOrDefault(true)
                                if (!pass) return false
                            }
                            else -> Unit
                        }
                    }
                }
            }
            return true
        }
        if (cfg.filterGroups.isNotEmpty()) {
            // Do not short-circuit OR-joined sub-screeners on a single group's condition.
            if (cfg.groupJoinMode == ConditionLogic.OR) return true
            // Fast pre-filter for nested Chartink-style filter groups: fail fast on mandatory ALL-mode
            // Market Cap / Fundamental / Technical / Margin checks without rejecting stocks awaiting OHLC or PDF hydration.
            for (group in cfg.filterGroups) {
                if (!group.enabled) continue
                val active = group.conditions.filter { it.enabled }
                if (active.isEmpty()) continue
                if (group.matchMode == ConditionMatchMode.ALL) {
                    for (inst in active) {
                        when (inst.type) {
                            ScreenerConditionType.MARKET_CAP,
                            ScreenerConditionType.FUNDAMENTAL_SCORE,
                            ScreenerConditionType.TECHNICAL_SCORE,
                            ScreenerConditionType.MARGIN_SCORE -> {
                                val pass = runCatching {
                                    evaluateConditionInstance(stock, inst)
                                }.getOrDefault(true)
                                if (!pass) return false
                            }
                            else -> Unit
                        }
                    }
                }
            }
            return true
        }

        // Only short-circuit strict AND clauses when overall mode is ALL and no OR top-level join exists.
        val hasTopLevelOr = cfg.overallMatchMode != ConditionMatchMode.ALL ||
            listOf(
                cfg.marketCapEnabled to cfg.marketCapJoin,
                cfg.volumeEnabled to cfg.volumeJoin,
                cfg.volumeSmaEnabled to cfg.volumeSmaJoin,
                cfg.technicalScoreEnabled to cfg.technicalScoreJoin,
                cfg.fundamentalScoreEnabled to cfg.fundamentalScoreJoin,
                cfg.downFrom52WHighEnabled to cfg.downFrom52WHighJoin,
                cfg.upFrom52WLowEnabled to cfg.upFrom52WLowJoin,
                cfg.priceVsMaEnabled to cfg.priceVsMaJoin,
                cfg.maCrossEnabled to cfg.maCrossJoin,
                cfg.priceIndicatorsEnabled to cfg.priceIndicatorsJoin,
                cfg.shareholdingPdfEnabled to cfg.shareholdingPdfJoin,
                cfg.returnPeriodEnabled to cfg.returnPeriodJoin,
                cfg.marginScoreEnabled to cfg.marginScoreJoin,
                cfg.unifiedScoreGateEnabled to cfg.unifiedScoreGateJoin,
                cfg.dynamicIndicatorsEnabled to cfg.dynamicIndicatorsJoin
            ).drop(1).any { (enabled, join) -> enabled && join == ConditionLogic.OR }

        if (hasTopLevelOr) {
            return !cfg.marketCapEnabled || evaluateMarketCapGroup(stock, cfg)
        }

        if (cfg.marketCapEnabled && !evaluateMarketCapGroup(stock, cfg)) return false

        val activeReturnRules = cfg.returnPeriodRules.filter { it.enabled }
        if (cfg.returnPeriodEnabled && activeReturnRules.isNotEmpty() && stock.returnSummary.hasAnyMultiPeriodData) {
            val returnResults = activeReturnRules.map { rule -> evaluateReturnPeriodRule(stock, rule) }
            val returnPass = evaluateMatchCount(
                results = returnResults,
                mode = cfg.returnPeriodMatchMode,
                minMatchCount = cfg.returnPeriodMinMatchCount
            )
            if (!returnPass) return false
        }

        val activeMarginRules = cfg.marginScoreRules.filter { it.enabled }
        if (cfg.marginScoreEnabled && activeMarginRules.isNotEmpty()) {
            val marginResults = activeMarginRules.map { rule -> evaluateMarginScoreRule(stock, rule) }
            val marginPass = evaluateMatchCount(
                results = marginResults,
                mode = cfg.marginScoreMatchMode,
                minMatchCount = cfg.marginScoreMinMatchCount
            )
            if (!marginPass) return false
        }

        val activeTsRules = cfg.technicalScoreRules.filter { it.enabled }
        if (cfg.technicalScoreEnabled && activeTsRules.isNotEmpty()) {
            val tsEvals = activeTsRules.map { rule ->
                val summary = stock.technicalsByTimeframe[rule.timeframe] ?: stock.technicals
                val passed = when {
                    rule.minScore != null -> when (rule.operator) {
                        RuleComparisonOperator.LESS_THAN -> summary.technicalScore < rule.minScore
                        else -> summary.technicalScore >= rule.minScore
                    }
                    rule.ratings.isNotEmpty() -> summary.technicalRating in rule.ratings
                    else -> true
                }
                passed to rule.joinOperator
            }
            if (!evaluateRuleGroup(tsEvals, cfg.technicalScoreMatchMode, cfg.technicalScoreMinMatchCount)) {
                return false
            }
        }

        val activeGrowthRules = cfg.fundamentalGrowthRules.filter { it.enabled }
        if (cfg.fundamentalScoreEnabled && (cfg.fundamentalTiers.isNotEmpty() || activeGrowthRules.isNotEmpty())) {
            val tierPass = if (cfg.fundamentalTiers.isEmpty()) true else {
                val fsScore = stock.fundamentalSummary.fundamentalScore
                val matches = cfg.fundamentalTiers.map { tier -> fsScore in tier.minScore..tier.maxScore }
                if (cfg.fundamentalMatchMode != null) {
                    evaluateMatchCount(matches, cfg.fundamentalMatchMode, cfg.fundamentalMinMatchCount)
                } else if (cfg.fundamentalInnerJoin == ConditionLogic.AND) {
                    matches.all { it }
                } else {
                    matches.any { it }
                }
            }
            if (!tierPass) return false
            if (activeGrowthRules.isNotEmpty()) {
                val growthPass = evaluateMatchCount(
                    results = activeGrowthRules.map { evaluateFundamentalGrowthRule(stock, it) },
                    mode = cfg.fundamentalGrowthMatchMode,
                    minMatchCount = cfg.fundamentalGrowthMinMatchCount
                )
                if (!growthPass) return false
            }
        }

        if (cfg.downFrom52WHighEnabled) {
            val activeRules = cfg.downFrom52WHighRules.filter { it.enabled }
            val highPass = if (activeRules.isNotEmpty()) {
                evaluateRuleGroup(
                    clauses = activeRules.map { evaluateWeek52HighRule(stock, it) to it.joinOperator },
                    matchMode = cfg.downFrom52WHighMatchMode,
                    minMatchCount = cfg.downFrom52WHighMinMatchCount
                )
            } else {
                val downPct = if (stock.week52High > 0.0) {
                    ((stock.week52High - stock.lastPrice) / stock.week52High) * 100.0
                } else -stock.downFrom52WHighPercent
                downPct > 5.0
            }
            if (!highPass) return false
        }

        if (cfg.upFrom52WLowEnabled) {
            val activeRules = cfg.upFrom52WLowRules.filter { it.enabled }
            val lowPass = if (activeRules.isNotEmpty()) {
                evaluateRuleGroup(
                    clauses = activeRules.map { evaluateWeek52LowRule(stock, it) to it.joinOperator },
                    matchMode = cfg.upFrom52WLowMatchMode,
                    minMatchCount = cfg.upFrom52WLowMinMatchCount
                )
            } else {
                val upPct = if (stock.week52Low > 0.0) {
                    ((stock.lastPrice - stock.week52Low) / stock.week52Low) * 100.0
                } else stock.upFrom52WLowPercent
                upPct > 15.0
            }
            if (!lowPass) return false
        }

        // Daily Volume rules can be pre-filtered directly against live TradingView volume averages
        if (cfg.volumeEnabled) {
            val activeVol = cfg.volumeRules.filter { it.enabled }
            if (activeVol.isNotEmpty() && activeVol.all { it.timeframe == ChartTimeframe.D1 }) {
                val volPass = evaluateRuleGroup(
                    clauses = activeVol.map { evaluateVolumeRule(stock, it) to it.joinOperator },
                    matchMode = cfg.volumeRulesMatchMode,
                    minMatchCount = cfg.volumeRulesMinMatchCount
                )
                if (!volPass) return false
            }
        }

        // Price vs MA rules backed by scanner MA bitmasks can pre-filter immediately
        if (cfg.priceVsMaEnabled) {
            val activePma = cfg.priceVsMaRules.filter { it.enabled }
            val allScannerBacked = activePma.isNotEmpty() && activePma.all { rule ->
                rule.leftOperand == PriceMaOperand.CURRENT_CLOSE &&
                    (rule.rightOperand == PriceMaOperand.CURRENT_MA || rule.rightOperand == PriceMaOperand.PREVIOUS_MA) &&
                    abs(rule.multiplier - 1.0) < 1e-6 &&
                    MovingAveragePeriod.entries.any { it.period == rule.period } &&
                    MovingAverageBitmask.hasData(stock.maSignalsByTimeframe[rule.timeframe] ?: 0L)
            }
            if (allScannerBacked) {
                val pmaPass = evaluateRuleGroup(
                    clauses = activePma.map { evaluatePriceVsMaRule(stock, it) to it.joinOperator },
                    matchMode = cfg.priceVsMaMatchMode,
                    minMatchCount = cfg.priceVsMaMinMatchCount
                )
                if (!pmaPass) return false
            }
        }

        return true
    }

    fun evaluateVolumeSurge(stock: IntradayStock, filter: VolumeWeekAvgFilter): Boolean = when (filter) {
        VolumeWeekAvgFilter.ALL -> true
        VolumeWeekAvgFilter.ABOVE_AVG -> stock.volumeVsWeekAvgPercent > 0.0
        VolumeWeekAvgFilter.SURGE_50 -> stock.volumeVsWeekAvgPercent > 50.0
        VolumeWeekAvgFilter.SURGE_100 -> stock.volumeVsWeekAvgPercent > 100.0
        VolumeWeekAvgFilter.SURGE_200 -> stock.volumeVsWeekAvgPercent > 200.0
        VolumeWeekAvgFilter.BELOW_AVG -> stock.volumeVsWeekAvgPercent < 0.0
    }

    fun matchesPriceRange(price: Double, filter: PriceRangeFilter): Boolean = when (filter) {
        PriceRangeFilter.UNDER_100 -> price < 100.0
        PriceRangeFilter.FROM_100_TO_500 -> price in 100.0..500.0
        PriceRangeFilter.FROM_500_TO_1500 -> price in 500.0..1_500.0
        PriceRangeFilter.FROM_1500_TO_5000 -> price in 1_500.0..5_000.0
        PriceRangeFilter.ABOVE_5000 -> price > 5_000.0
    }

    private fun matchesRsiZone(rsi: Double, zone: RsiZone): Boolean = when (zone) {
        RsiZone.ALL -> true
        RsiZone.OVERSOLD -> rsi < 35.0
        RsiZone.NEUTRAL -> rsi in 35.0..65.0
        RsiZone.BULLISH -> rsi > 60.0
        RsiZone.OVERBOUGHT -> rsi > 70.0
    }

    private fun matchesMacdFilter(isBullish: Boolean, filter: MacdSignalFilter): Boolean = when (filter) {
        MacdSignalFilter.ALL -> true
        MacdSignalFilter.BULLISH -> isBullish
        MacdSignalFilter.BEARISH -> !isBullish
    }

    private fun matchesChangeFilter(changePercent: Double, filter: ChangePercentFilter): Boolean = when (filter) {
        ChangePercentFilter.ALL -> true
        ChangePercentFilter.UP_2_PLUS -> changePercent >= 2.0
        ChangePercentFilter.POSITIVE -> changePercent > 0.0
        ChangePercentFilter.NEGATIVE -> changePercent < 0.0
        ChangePercentFilter.DOWN_2_PLUS -> changePercent <= -2.0
    }

    /**
     * Resolves chronological real OHLCV candles for the requested timeframe.
     * Prefers the deepest real hydrated candle series (e.g., full 5m/D1 history resampled on demand)
     * and never fabricates dummy candles.
     */
    fun resolveOhlcCandles(stock: IntradayStock, timeframe: ChartTimeframe): List<OhlcCandle> {
        val raw = when (timeframe) {
            ChartTimeframe.M1 -> stock.candlesByTimeframe[ChartTimeframe.M1].orEmpty()
            ChartTimeframe.M5 -> {
                val deep = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M5].orEmpty()
                val direct = stock.candlesByTimeframe[ChartTimeframe.M5].orEmpty()
                if (deep.size >= direct.size) deep else direct
            }
            ChartTimeframe.M10 -> {
                val direct = stock.candlesByTimeframe[ChartTimeframe.M10].orEmpty()
                val deep5m = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M5].orEmpty()
                    .ifEmpty { stock.candlesByTimeframe[ChartTimeframe.M5].orEmpty() }
                val resampled = if (deep5m.isNotEmpty()) TechnicalIndicators.resampleIntradayCandles(deep5m, 600L) else emptyList()
                if (resampled.size > direct.size) resampled else direct
            }
            ChartTimeframe.M15 -> {
                val direct = stock.candlesByTimeframe[ChartTimeframe.M15].orEmpty()
                val deep5m = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M5].orEmpty()
                val resampled = if (deep5m.isNotEmpty()) TechnicalIndicators.resampleIntradayCandles(deep5m, 900L) else emptyList()
                if (resampled.size > direct.size) resampled else direct
            }
            ChartTimeframe.M30 -> {
                val direct = stock.candlesByTimeframe[ChartTimeframe.M30].orEmpty()
                val deep5m = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M5].orEmpty()
                val resampled = if (deep5m.isNotEmpty()) TechnicalIndicators.resampleIntradayCandles(deep5m, 1800L) else emptyList()
                if (resampled.size > direct.size) resampled else direct
            }
            ChartTimeframe.H1 -> {
                val direct = stock.candlesByTimeframe[ChartTimeframe.H1].orEmpty()
                val deep5m = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.M5].orEmpty()
                val resampled = if (deep5m.isNotEmpty()) TechnicalIndicators.resampleIntradayCandles(deep5m, 3600L) else emptyList()
                if (resampled.size > direct.size) resampled else direct
            }
            ChartTimeframe.D1 -> {
                val deep = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1].orEmpty()
                val direct = stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty()
                if (deep.size >= direct.size) deep else direct
            }
            ChartTimeframe.W1 -> {
                val direct = stock.candlesByTimeframe[ChartTimeframe.W1].orEmpty()
                val deepD1 = stock.candlesByPriceTimeframe[PriceIndicatorTimeframe.D1].orEmpty()
                    .ifEmpty { stock.candlesByTimeframe[ChartTimeframe.D1].orEmpty() }
                val resampled = if (deepD1.isNotEmpty()) TechnicalIndicators.resampleWeeklyCandles(deepD1) else emptyList()
                if (resampled.size > direct.size) resampled else direct
            }
        }
        if (raw.size < 2) return raw
        for (i in 1 until raw.size) {
            if (raw[i].timestampSec < raw[i - 1].timestampSec) {
                return raw.sortedBy { it.timestampSec }
            }
        }
        return raw
    }

    /**
     * Computes the Volume Simple Moving Average of length [smaPeriod] ending at [candlesAgo]
     * candles before the current (latest) candle. Returns null if real OHLCV history is insufficient.
     */
    fun computeVolumeSmaAtOffset(
        candles: List<OhlcCandle>,
        candlesAgo: Int,
        smaPeriod: Int
    ): Double? {
        if (candles.isEmpty()) return null
        val n = candlesAgo.coerceAtLeast(0)
        val period = smaPeriod.coerceAtLeast(1)
        val anchorIdx = candles.lastIndex - n
        val startIdx = anchorIdx - period + 1
        if (anchorIdx < 0 || startIdx < 0) return null
        var sum = 0.0
        for (i in startIdx..anchorIdx) {
            sum += candles[i].volume.toDouble()
        }
        return sum / period.toDouble()
    }

    /**
     * Evaluates: [Timeframe] Volume [> / <] (N Candles Ago Volume SMA(x)) * y.
     * Uses exact OHLCV candles when hydrated; falls back cleanly to real TradingView NSE/BSE
     * daily volume averages for Daily rules when deep Yahoo candles are not yet hydrated across
     * all 5,400+ stocks (preventing false 0/5463 counts).
     */
    fun evaluateVolumeRule(stock: IntradayStock, rule: VolumeConditionRule): Boolean {
        val vgMetric = rule.vgMetric
        if (vgMetric != null) {
            val threshold = rule.vgThreshold ?: return false
            if (!threshold.isFinite()) return false
            val actual: Double? = if (vgMetric.vgTimeframeKey != null) {
                val tf = com.example.data.repository.VgTimeframe.fromLabel(vgMetric.vgTimeframeKey) ?: return false
                com.example.data.repository.UnifiedVolumeGainerEngine.getScore(stock.metadata.symbol, tf)?.toDouble()
            } else {
                val vgResult = VolumeGainerEngine.getResult(stock.metadata.symbol) ?: return false
                when (vgMetric) {
                    VolumeGainerPresetMetric.PREV_PCT -> vgResult.prevChangePct
                    VolumeGainerPresetMetric.SMA_5_PCT -> vgResult.sma5ChangePct
                    VolumeGainerPresetMetric.SMA_10_PCT -> vgResult.sma10ChangePct
                    VolumeGainerPresetMetric.SMA_20_PCT -> vgResult.sma20ChangePct
                    VolumeGainerPresetMetric.SMA_30_PCT -> vgResult.sma30ChangePct
                    VolumeGainerPresetMetric.SMA_50_PCT -> vgResult.sma50ChangePct
                    VolumeGainerPresetMetric.SMA_100_PCT -> vgResult.sma100ChangePct
                    VolumeGainerPresetMetric.SMA_200_PCT -> vgResult.sma200ChangePct
                    VolumeGainerPresetMetric.VG_SCORE -> if (vgResult.hasData) vgResult.vgScore.toDouble() else null
                    else -> null
                }
            }
            if (actual == null || !actual.isFinite()) return false
            val op = rule.vgOperator ?: VolumeGainerOperator.GT
            return when (op) {
                VolumeGainerOperator.GT -> actual > threshold
                VolumeGainerOperator.GTE -> actual >= threshold
                VolumeGainerOperator.LT -> actual < threshold
                VolumeGainerOperator.LTE -> actual <= threshold
            }
        }
        val multiplier = rule.multiplier
        if (!multiplier.isFinite() || multiplier <= 0.0) return false
        val candles = resolveOhlcCandles(stock, rule.timeframe)
        if (candles.isNotEmpty()) {
            val currentVolume = candles.last().volume.toDouble()
            if (currentVolume <= 0.0) return false
            val volumeSma = computeVolumeSmaAtOffset(
                candles = candles,
                candlesAgo = rule.candlesAgo,
                smaPeriod = rule.smaPeriod
            ) ?: return false
            if (volumeSma <= 0.0) return false
            val threshold = volumeSma * multiplier
            return when (rule.operator) {
                RuleComparisonOperator.LESS_THAN -> currentVolume < threshold
                else -> currentVolume > threshold
            }
        }
        // Real live TradingView volume baseline fallback for unhydrated stocks
        if (stock.volume > 0L) {
            val baseline = when {
                rule.timeframe == ChartTimeframe.D1 -> when {
                    rule.smaPeriod <= 7 -> stock.dailyWeekAvgVolume.toDouble()
                    rule.smaPeriod <= 16 -> stock.fifteenDayAvgVolume.toDouble()
                    rule.smaPeriod <= 24 -> {
                        val d15 = stock.fifteenDayAvgVolume.toDouble()
                        val d30 = stock.oneMonthAvgVolume.toDouble()
                        when {
                            d15 > 0.0 && d30 > 0.0 -> (d15 + d30) / 2.0
                            d15 > 0.0 -> d15
                            else -> d30
                        }
                    }
                    else -> stock.oneMonthAvgVolume.toDouble()
                }.takeIf { it > 0.0 } ?: stock.weekAvgVolume.toDouble()
                rule.timeframe.isIntraday -> stock.weekAvgVolume.toDouble()
                else -> 0.0
            }
            if (baseline <= 0.0) return false
            val threshold = baseline * multiplier
            return when (rule.operator) {
                RuleComparisonOperator.LESS_THAN -> stock.volume.toDouble() < threshold
                else -> stock.volume.toDouble() > threshold
            }
        }
        return false
    }

    /**
     * Computes exact Close SMA(N) or EMA(N) at [targetIndex] directly from real OHLCV candles.
     * Supports EMA and SMA independently for any positive integer N >= 1.
     */
    fun computeCloseMovingAverageAt(
        candles: List<OhlcCandle>,
        maType: MovingAverageType,
        period: Int,
        targetIndex: Int
    ): Double? {
        val n = period.coerceAtLeast(1)
        if (candles.isEmpty() || targetIndex !in candles.indices) return null
        if (targetIndex < n - 1) return null
        if (n == 1) return candles[targetIndex].close

        return when (maType) {
            MovingAverageType.SMA -> {
                var sum = 0.0
                for (i in (targetIndex - n + 1)..targetIndex) {
                    sum += candles[i].close
                }
                sum / n.toDouble()
            }
            MovingAverageType.EMA -> {
                var seedSum = 0.0
                for (i in 0 until n) {
                    seedSum += candles[i].close
                }
                var ema = seedSum / n.toDouble()
                val k = 2.0 / (n + 1.0)
                for (i in n..targetIndex) {
                    ema = candles[i].close * k + ema * (1.0 - k)
                }
                ema
            }
        }
    }

    private fun resolvePriceMaOperandValue(
        candles: List<OhlcCandle>,
        operand: PriceMaOperand,
        maType: MovingAverageType,
        period: Int
    ): Double? {
        if (candles.isEmpty()) return null
        val currIdx = candles.lastIndex
        val prevIdx = currIdx - 1
        return when (operand) {
            PriceMaOperand.CURRENT_CLOSE -> candles[currIdx].close
            PriceMaOperand.PREVIOUS_CLOSE -> if (prevIdx >= 0) candles[prevIdx].close else null
            PriceMaOperand.CURRENT_MA -> computeCloseMovingAverageAt(candles, maType, period, currIdx)
            PriceMaOperand.PREVIOUS_MA -> if (prevIdx >= 0) {
                computeCloseMovingAverageAt(candles, maType, period, prevIdx)
            } else null
        }
    }

    /**
     * Evaluates dynamic Price / Moving Average comparisons:
     * `[Timeframe] [Left Operand] [> / <] ([Right Operand / EMA|SMA(x)]) * [y]`
     * Uses exact OHLCV candles when hydrated; falls back to real TradingView multi-timeframe
     * MA bitmasks & live EMA20/EMA50/previousClose across all 5,400+ stocks when unhydrated.
     */
    private fun comparePriceMa(
        leftVal: Double,
        rightVal: Double,
        rule: PriceVsMaConditionRule
    ): Boolean = when (rule.effectiveComparisonOp()) {
        PriceMaComparisonOperator.GT -> leftVal > rightVal
        PriceMaComparisonOperator.GTE -> leftVal >= rightVal
        PriceMaComparisonOperator.LT -> leftVal < rightVal
        PriceMaComparisonOperator.LTE -> leftVal <= rightVal
        PriceMaComparisonOperator.EQ -> abs(leftVal - rightVal) <= 1e-3
    }

    fun evaluatePriceVsMaRule(
        stock: IntradayStock,
        rule: PriceVsMaConditionRule,
        useIncompleteCandle: Boolean = true
    ): Boolean {
        val multiplier = rule.multiplier.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        val period = rule.period.coerceAtLeast(1)
        val candles = if (useIncompleteCandle) {
            PriceIndicatorCalculator.candlesForTimeframe(
                stock = stock,
                timeframe = rule.timeframe.toPriceIndicatorTimeframe(),
                useIncompleteCandle = true
            ).ifEmpty { resolveOhlcCandles(stock, rule.timeframe) }
        } else {
            PriceIndicatorCalculator.candlesForTimeframe(
                stock = stock,
                timeframe = rule.timeframe.toPriceIndicatorTimeframe(),
                useIncompleteCandle = false
            )
        }

        // In Live Candle (LTP) mode, use TechnicalScoreHub as single source of truth for Close vs EMA N.
        // In Completed Candle (Close) mode, evaluate strictly against the last closed bar (zero repainting).
        if (useIncompleteCandle &&
            rule.maType == MovingAverageType.EMA &&
            rule.leftOperand == PriceMaOperand.CURRENT_CLOSE &&
            rule.rightOperand == PriceMaOperand.CURRENT_MA
        ) {
            val liveClose = QuoteHub.resolveLiveSnapshot(QuoteHub.sharedLiveQuotes.value, stock.metadata.symbol)
                ?.ltp?.takeIf { it.isFinite() && it > 0.0 }
                ?: stock.lastPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: candles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            val hubEma = TechnicalScoreHub.getEmaValue(stock.metadata.symbol, rule.timeframe, period)
            if (hubEma != null && liveClose != null && hubEma.isFinite() && hubEma > 0.0) {
                return comparePriceMa(liveClose, hubEma * multiplier, rule)
            }
            if (candles.isNotEmpty()) {
                val calcClose = liveClose ?: candles.last().close
                val calcEma = MultiTimeframeTechnicalCalculator.computeLatestEmaValue(
                    rawCandles = candles,
                    period = period,
                    livePrice = calcClose
                ) ?: return false
                return comparePriceMa(calcClose, calcEma * multiplier, rule)
            }
            if (rule.comparisonOp != null) return false
        }

        if (candles.isNotEmpty()) {
            val leftVal = resolvePriceMaOperandValue(candles, rule.leftOperand, rule.maType, period) ?: return false
            val rightVal = resolvePriceMaOperandValue(candles, rule.rightOperand, rule.maType, period) ?: return false
            if (!leftVal.isFinite() || !rightVal.isFinite()) return false
            return comparePriceMa(leftVal, rightVal * multiplier, rule)
        }

        // Real live TradingView scanner fallback for unhydrated stocks across all timeframes
        if (rule.leftOperand == PriceMaOperand.CURRENT_CLOSE &&
            (rule.rightOperand == PriceMaOperand.CURRENT_MA || rule.rightOperand == PriceMaOperand.PREVIOUS_MA)
        ) {
            if (rule.timeframe == ChartTimeframe.D1 && rule.maType == MovingAverageType.EMA) {
                val exactEma = when (period) {
                    20 -> stock.technicals.ema20Series.lastOrNull()?.takeIf { it > 0.0 }
                    50 -> stock.technicals.ema50Series.lastOrNull()?.takeIf { it > 0.0 }
                    else -> null
                }
                if (exactEma != null && stock.lastPrice > 0.0) {
                    return comparePriceMa(stock.lastPrice, exactEma * multiplier, rule)
                }
            }
            if (abs(multiplier - 1.0) < 1e-6) {
                val stdPeriod = MovingAveragePeriod.entries.firstOrNull { it.period == period }
                val mask = stock.maSignalsByTimeframe[rule.timeframe] ?: 0L
                if (stdPeriod != null && MovingAverageBitmask.hasData(mask)) {
                    val closeAbove = MovingAverageBitmask.isCloseAbove(mask, rule.maType, stdPeriod)
                    return when (rule.effectiveComparisonOp()) {
                        PriceMaComparisonOperator.LT, PriceMaComparisonOperator.LTE -> !closeAbove
                        PriceMaComparisonOperator.GT, PriceMaComparisonOperator.GTE, PriceMaComparisonOperator.EQ -> closeAbove
                    }
                }
            }
        } else if (rule.leftOperand == PriceMaOperand.CURRENT_CLOSE &&
            rule.rightOperand == PriceMaOperand.PREVIOUS_CLOSE &&
            rule.timeframe == ChartTimeframe.D1 &&
            stock.lastPrice > 0.0 && stock.previousClose > 0.0
        ) {
            return comparePriceMa(stock.lastPrice, stock.previousClose * multiplier, rule)
        }
        return false
    }

    /**
     * Evaluates EMA / SMA Crossover rule:
     * - Dynamic formula: `([leftMaType] [leftPeriod]) [> / <] ([rightMaType] [rightPeriod])`
     *   on any selected timeframe (`5m`, `15m`, `30m`, `1h`, `Daily`), using exact OHLCV candles
     *   first and real TradingView multi-timeframe MA bitmasks / live EMAs when unhydrated.
     * - Legacy preset pairs: preserves full compatibility with previously saved screeners.
     */
    fun evaluateMaCrossRule(
        stock: IntradayStock,
        rule: MaCrossConditionRule,
        useIncompleteCandle: Boolean = false
    ): Boolean {
        if (rule.isDynamicFormula()) {
            val leftPeriod = (rule.leftPeriod ?: 5).coerceAtLeast(1)
            val rightPeriod = (rule.rightPeriod ?: 10).coerceAtLeast(1)
            val candles = if (useIncompleteCandle) {
                PriceIndicatorCalculator.candlesForTimeframe(
                    stock = stock,
                    timeframe = rule.timeframe.toPriceIndicatorTimeframe(),
                    useIncompleteCandle = true
                ).ifEmpty { resolveOhlcCandles(stock, rule.timeframe) }
            } else {
                PriceIndicatorCalculator.candlesForTimeframe(
                    stock = stock,
                    timeframe = rule.timeframe.toPriceIndicatorTimeframe(),
                    useIncompleteCandle = false
                )
            }
            if (candles.size >= max(leftPeriod, rightPeriod)) {
                val currIdx = candles.lastIndex
                val leftVal = computeCloseMovingAverageAt(candles, rule.leftMaType, leftPeriod, currIdx)
                val rightVal = computeCloseMovingAverageAt(candles, rule.rightMaType, rightPeriod, currIdx)
                if (leftVal != null && rightVal != null && leftVal.isFinite() && rightVal.isFinite()) {
                    return when (rule.operator) {
                        RuleComparisonOperator.LESS_THAN -> leftVal < rightVal
                        else -> leftVal > rightVal
                    }
                }
            }
            // Real live TradingView scanner fallback for unhydrated stocks across all timeframes
            if (rule.leftMaType == rule.rightMaType) {
                val leftStd = MovingAveragePeriod.entries.firstOrNull { it.period == leftPeriod }
                val rightStd = MovingAveragePeriod.entries.firstOrNull { it.period == rightPeriod }
                val mask = stock.maSignalsByTimeframe[rule.timeframe] ?: 0L
                if (leftStd != null && rightStd != null && leftStd != rightStd && MovingAverageBitmask.hasData(mask)) {
                    val leftAboveRight = if (leftStd.bitIndex < rightStd.bitIndex) {
                        MovingAverageBitmask.isFastAboveSlow(mask, rule.leftMaType, leftStd, rightStd)
                    } else {
                        !MovingAverageBitmask.isFastAboveSlow(mask, rule.leftMaType, rightStd, leftStd)
                    }
                    return when (rule.operator) {
                        RuleComparisonOperator.LESS_THAN -> !leftAboveRight
                        else -> leftAboveRight
                    }
                }
                if (rule.timeframe == ChartTimeframe.D1 && rule.leftMaType == MovingAverageType.EMA) {
                    val ema20 = stock.technicals.ema20Series.lastOrNull()?.takeIf { it > 0.0 }
                    val ema50 = stock.technicals.ema50Series.lastOrNull()?.takeIf { it > 0.0 }
                    if (ema20 != null && ema50 != null) {
                        val lv = if (leftPeriod == 20) ema20 else if (leftPeriod == 50) ema50 else null
                        val rv = if (rightPeriod == 20) ema20 else if (rightPeriod == 50) ema50 else null
                        if (lv != null && rv != null) {
                            return when (rule.operator) {
                                RuleComparisonOperator.LESS_THAN -> lv < rv
                                else -> lv > rv
                            }
                        }
                    }
                }
            }
            return false
        }

        // Legacy preset pairs fallback
        val mask = stock.maSignalsByTimeframe[rule.timeframe] ?: 0L
        if (rule.pairs.isEmpty()) return true
        val pairResults = rule.pairs.map { pair ->
            MovingAverageBitmask.isFastAboveSlow(mask, rule.maType, pair.fast, pair.slow)
        }
        val effectiveMode = rule.matchMode ?: if (rule.innerJoin == ConditionLogic.AND) {
            ConditionMatchMode.ALL
        } else {
            ConditionMatchMode.ANY
        }
        return evaluateMatchCount(pairResults, effectiveMode, rule.minMatchCount)
    }

    /**
     * Evaluates boolean clauses joined by per-clause AND / OR operators using standard
     * boolean precedence (contiguous AND-joined items form groups; OR starts a new group).
     */
    fun evaluateJoinedConditions(clauses: List<Pair<Boolean, ConditionLogic>>): Boolean {
        if (clauses.isEmpty()) return true
        val groups = mutableListOf<MutableList<Boolean>>()
        var currentGroup = mutableListOf(clauses.first().first)
        for (i in 1 until clauses.size) {
            val (value, joinOp) = clauses[i]
            if (joinOp == ConditionLogic.AND) {
                currentGroup.add(value)
            } else {
                groups.add(currentGroup)
                currentGroup = mutableListOf(value)
            }
        }
        groups.add(currentGroup)
        return groups.any { group -> group.all { it } }
    }

    private fun matchesPreset(
        stock: IntradayStock,
        preset: ScreenerPreset,
        timeframe: ChartTimeframe = ChartTimeframe.M5
    ): Boolean {
        val tech = stock.technicalsByTimeframe[timeframe] ?: stock.technicals
        return when (preset) {
            ScreenerPreset.ALL_ACTIVE -> true
            ScreenerPreset.TOP_GAINERS -> stock.changePercent > 0.0
            ScreenerPreset.TOP_LOSERS -> stock.changePercent < 0.0
            ScreenerPreset.VOLUME_SHOCKERS -> stock.volumeVsWeekAvgPercent >= 25.0 || tech.volumeRatio >= 1.25
            ScreenerPreset.BREAKOUTS -> (
                tech.primarySignal == IntradaySignal.VWAP_BREAKOUT ||
                    tech.primarySignal == IntradaySignal.MACD_BULLISH ||
                    tech.primarySignal == IntradaySignal.VOLUME_SURGE
                ) || (tech.vwap > 0.0 && stock.lastPrice > tech.vwap && tech.isMacdBullish)
            ScreenerPreset.NEAR_DAY_HIGH -> {
                val range = (stock.dayHigh - stock.dayLow).coerceAtLeast(0.01)
                ((stock.dayHigh - stock.lastPrice) / range) <= 0.25
            }
            ScreenerPreset.STRONG_BUY_TS ->
                tech.technicalRating == ScoreRating.STRONG_BUY || tech.technicalRating == ScoreRating.BUY
            ScreenerPreset.STRONG_FUNDAMENTALS -> stock.fundamentalSummary.fundamentalScore >= 70
            ScreenerPreset.ABOVE_VWAP -> tech.vwap > 0.0 && stock.lastPrice > tech.vwap
            ScreenerPreset.VWAP_BREAKOUT -> tech.primarySignal == IntradaySignal.VWAP_BREAKOUT ||
                (tech.vwap > 0.0 && stock.lastPrice > tech.vwap && stock.previousClose <= tech.vwap)
            ScreenerPreset.RSI_BULLISH -> tech.rsi14 > 60.0
            ScreenerPreset.RSI_OVERSOLD_REVERSAL -> tech.rsi14 < 35.0
            ScreenerPreset.MACD_BULLISH_CROSS -> tech.isMacdBullish && tech.macdHistogram > 0.0
            ScreenerPreset.EMA_20_ABOVE_50 -> {
                val ema20 = tech.ema20Series.lastOrNull()?.takeIf { it > 0.0 }
                val ema50 = tech.ema50Series.lastOrNull()?.takeIf { it > 0.0 }
                if (ema20 != null && ema50 != null) {
                    ema20 > ema50 && stock.lastPrice > ema20
                } else {
                    val bits = stock.maSignalsByTimeframe[timeframe]
                        ?: stock.maSignalsByTimeframe[ChartTimeframe.D1]
                        ?: 0L
                    MovingAverageBitmask.isFastAboveSlow(
                        bits,
                        MovingAverageType.EMA,
                        MovingAveragePeriod.P20,
                        MovingAveragePeriod.P50
                    ) && MovingAverageBitmask.isCloseAbove(
                        bits,
                        MovingAverageType.EMA,
                        MovingAveragePeriod.P20
                    )
                }
            }
            ScreenerPreset.BULLISH_CONFLUENCE -> tech.rsi14 in 55.0..75.0 &&
                tech.isMacdBullish &&
                tech.macdHistogram > 0.0 &&
                tech.vwap > 0.0 &&
                stock.lastPrice > tech.vwap
            ScreenerPreset.VOLUME_VWAP_SURGE -> (tech.volumeRatio >= 1.5 || stock.volumeVsWeekAvgPercent >= 30.0) &&
                tech.vwap > 0.0 &&
                stock.lastPrice > tech.vwap &&
                stock.changePercent > 0.0
        }
    }
}
