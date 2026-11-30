package com.example.domain.indicator

import com.example.domain.model.ChangePercentFilter
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MacdSignalFilter
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.MovingAverageType
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.PriceMaOperand
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.RsiZone
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerPreset
import com.example.domain.model.SortOption
import com.example.domain.model.VolumeConditionRule
import com.example.domain.model.VolumeWeekAvgFilter
import com.example.domain.model.Week52HighFilter
import com.example.domain.model.Week52LowFilter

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
    val selectedPriceRanges: Set<PriceRangeFilter> = emptySet()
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
        get() = when (effectiveMatchMode) {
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
                if (conditionConfig.volumeEnabled) add("Vol")
                if (conditionConfig.technicalScoreEnabled) add("TS")
                if (conditionConfig.fundamentalScoreEnabled) add("FS")
                if (conditionConfig.sectorEnabled && conditionConfig.sectors.isNotEmpty()) {
                    add(conditionConfig.sectors.first())
                }
                if (conditionConfig.priceRangeEnabled) add("Price")
                if (conditionConfig.priceVsMaEnabled) add("Close>MA")
                if (conditionConfig.maCrossEnabled) add("MA Cross")
                if (conditionConfig.priceIndicatorsEnabled) add("Price Ind")
                if (conditionConfig.overallMatchMode != ConditionMatchMode.ALL) {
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
        selectedPriceRanges = selectedPriceRanges.toList()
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
    selectedPriceRanges = selectedPriceRanges.toSet()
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

    fun filterAndSort(stocks: List<IntradayStock>, c: ScreenerCriteria): List<IntradayStock> {
        val uniqueStocks = ExchangeDeduplicator.deduplicateDomainStocks(stocks)
        val q = c.query.trim().lowercase()
        val hasPositiveVolumeMovers = c.screenerTab == GrowwScreenerTab.VOLUME_SHOCKERS &&
            uniqueStocks.any { it.volumeVsWeekAvgPercent > 0.0 || it.technicals.volumeRatio >= 1.05 }

        val filtered = uniqueStocks.filter { stock ->
            val matchesQuery = q.isEmpty() ||
                stock.metadata.ticker.lowercase().contains(q) ||
                stock.metadata.companyName.lowercase().contains(q) ||
                stock.metadata.sector.lowercase().contains(q)

            if (!matchesQuery) return@filter false

            val matchesTab = when (c.screenerTab) {
                GrowwScreenerTab.INTRADAY -> true
                GrowwScreenerTab.MOST_BOUGHT -> stock.metadata.isGrowwMostBought
                GrowwScreenerTab.MTF_MOST_TRADED -> stock.metadata.mtfLeverage != null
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
                val presetPass = c.selectedPresets.isEmpty() || c.selectedPresets.any { matchesPreset(stock, it) }
                return@filter presetPass && evaluateConditionConfig(stock, c.conditionConfig)
            }

            if (c.marketCapMin != MarketCapMinFilter.ALL && stock.metadata.marketCapCr <= c.marketCapMin.minCrores) {
                return@filter false
            }

            val activeTech = stock.technicalsByTimeframe[c.timeframe] ?: stock.technicals

            // Each condition category evaluates true if the stock satisfies ANY of its selected attributes.
            // Multiple active condition categories combine via Match ALL, Match ANY, or Match at least N.
            val conditions = buildList<Boolean> {
                if (c.selectedPresets.isNotEmpty()) {
                    add(c.selectedPresets.any { matchesPreset(stock, it) })
                }
                if (c.selectedCaps.isNotEmpty()) {
                    add(stock.metadata.marketCapCategory in c.selectedCaps)
                }
                if (c.selectedSectors.isNotEmpty()) {
                    add(stock.metadata.sector in c.selectedSectors)
                }
                if (c.selectedPriceRanges.isNotEmpty()) {
                    add(c.selectedPriceRanges.any { matchesPriceRange(stock.lastPrice, it) })
                }
                if (c.selectedRsiZones.isNotEmpty()) {
                    add(c.selectedRsiZones.any { matchesRsiZone(activeTech.rsi14, it) })
                }
                if (c.selectedMacdFilters.isNotEmpty()) {
                    add(c.selectedMacdFilters.any { matchesMacdFilter(activeTech.isMacdBullish, it) })
                }
                if (c.selectedChanges.isNotEmpty()) {
                    add(c.selectedChanges.any { matchesChangeFilter(stock.changePercent, it) })
                }
                if (c.selectedVolWeekAvgs.isNotEmpty()) {
                    add(c.selectedVolWeekAvgs.any { evaluateVolumeSurge(stock, it) })
                }
                if (c.selected52WHighs.isNotEmpty()) {
                    add(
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
                    add(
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
                    add(activeTech.technicalRating in c.selectedTsRatings)
                }
                if (c.selectedFsRatings.isNotEmpty()) {
                    add(stock.fundamentalSummary.fundamentalRating in c.selectedFsRatings)
                }
            }

            evaluateMatchCount(conditions, c.effectiveMatchMode, c.effectiveMinMatchCount)
        }

        return when (c.sortOption) {
            SortOption.CHANGE_DESC -> filtered.sortedByDescending { it.changePercent }
            SortOption.CHANGE_ASC -> filtered.sortedBy { it.changePercent }
            SortOption.VOL_WEEK_AVG_DESC -> filtered.sortedByDescending { it.volumeVsWeekAvgPercent }
            SortOption.TRADED_VALUE_DESC -> filtered.sortedByDescending { it.lastPrice * it.volume.toDouble() }
            SortOption.POPULARITY_DESC -> filtered.sortedWith(
                compareBy<IntradayStock> { it.metadata.mostBoughtRank }
                    .thenByDescending { it.volumeVsWeekAvgPercent }
            )
            SortOption.DOWN_52W_HIGH_DESC -> filtered.sortedByDescending { it.downFrom52WHighPercent }
            SortOption.UP_52W_LOW_DESC -> filtered.sortedByDescending { it.upFrom52WLowPercent }
            SortOption.TECH_SCORE_DESC -> filtered.sortedByDescending {
                (it.technicalsByTimeframe[c.timeframe] ?: it.technicals).technicalScore
            }
            SortOption.FUND_SCORE_DESC -> filtered.sortedByDescending { it.fundamentalSummary.fundamentalScore }
            SortOption.VOLUME_DESC -> filtered.sortedByDescending { it.volume }
            SortOption.RSI_DESC -> filtered.sortedByDescending {
                (it.technicalsByTimeframe[c.timeframe] ?: it.technicals).rsi14
            }
            SortOption.PRICE_DESC -> filtered.sortedByDescending { it.lastPrice }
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

    fun evaluateConditionConfig(stock: IntradayStock, cfg: ScreenerConditionConfig): Boolean {
        val topLevel = buildList<Pair<Boolean, ConditionLogic>> {
            if (cfg.marketCapEnabled) {
                val minCapPass = cfg.marketCapMin == MarketCapMinFilter.ALL ||
                    stock.metadata.marketCapCr > cfg.marketCapMin.minCrores
                val categoryPass = cfg.marketCapCategories.isEmpty() ||
                    stock.metadata.marketCapCategory in cfg.marketCapCategories
                add((minCapPass && categoryPass) to cfg.marketCapJoin)
            }

            if (cfg.volumeEnabled) {
                val activeRules = cfg.volumeRules.filter { it.enabled }
                val volMatch = if (activeRules.isEmpty()) {
                    true
                } else {
                    evaluateJoinedConditions(
                        activeRules.map { rule ->
                            evaluateVolumeRule(stock, rule) to rule.joinOperator
                        }
                    )
                }
                add(volMatch to cfg.volumeJoin)
            }

            if (cfg.technicalScoreEnabled && cfg.technicalScoreRules.isNotEmpty()) {
                val tsEvaluations = cfg.technicalScoreRules.map { rule ->
                    val summary = stock.technicalsByTimeframe[rule.timeframe] ?: stock.technicals
                    val passed = when {
                        rule.minScore != null -> summary.technicalScore >= rule.minScore
                        rule.ratings.isNotEmpty() -> summary.technicalRating in rule.ratings
                        else -> true
                    }
                    passed to rule.joinOperator
                }
                val tsMatch = if (cfg.technicalScoreMatchMode != null) {
                    evaluateMatchCount(
                        results = tsEvaluations.map { it.first },
                        mode = cfg.technicalScoreMatchMode,
                        minMatchCount = cfg.technicalScoreMinMatchCount
                    )
                } else {
                    evaluateJoinedConditions(tsEvaluations)
                }
                add(tsMatch to cfg.technicalScoreJoin)
            }

            if (cfg.fundamentalScoreEnabled && cfg.fundamentalTiers.isNotEmpty()) {
                val fsScore = stock.fundamentalSummary.fundamentalScore
                val matches = cfg.fundamentalTiers.map { tier -> fsScore in tier.minScore..tier.maxScore }
                val fsMatch = if (cfg.fundamentalMatchMode != null) {
                    evaluateMatchCount(matches, cfg.fundamentalMatchMode, cfg.fundamentalMinMatchCount)
                } else if (cfg.fundamentalInnerJoin == ConditionLogic.AND) {
                    matches.all { it }
                } else {
                    matches.any { it }
                }
                add(fsMatch to cfg.fundamentalScoreJoin)
            }

            if (cfg.downFrom52WHighEnabled) {
                val price = stock.candlesByTimeframe[cfg.downFrom52WHighTimeframe]?.lastOrNull()?.close
                    ?: stock.lastPrice
                val downPct = if (stock.week52High > 0.0) {
                    ((stock.week52High - price) / stock.week52High) * 100.0
                } else {
                    -stock.downFrom52WHighPercent
                }
                add((downPct > 5.0) to cfg.downFrom52WHighJoin)
            }

            if (cfg.upFrom52WLowEnabled) {
                val price = stock.candlesByTimeframe[cfg.upFrom52WLowTimeframe]?.lastOrNull()?.close
                    ?: stock.lastPrice
                val upPct = if (stock.week52Low > 0.0) {
                    ((price - stock.week52Low) / stock.week52Low) * 100.0
                } else {
                    stock.upFrom52WLowPercent
                }
                add((upPct > 15.0) to cfg.upFrom52WLowJoin)
            }

            if (cfg.priceVsMaEnabled) {
                val activeRules = cfg.priceVsMaRules.filter { it.enabled }
                val pmaMatch = if (activeRules.isEmpty()) {
                    true
                } else {
                    evaluateJoinedConditions(
                        activeRules.map { rule ->
                            evaluatePriceVsMaRule(stock, rule) to rule.joinOperator
                        }
                    )
                }
                add(pmaMatch to cfg.priceVsMaJoin)
            }

            if (cfg.maCrossEnabled && cfg.maCrossRules.isNotEmpty()) {
                val macEvaluations = cfg.maCrossRules.map { rule ->
                    val mask = stock.maSignalsByTimeframe[rule.timeframe] ?: 0L
                    val passed = if (rule.pairs.isEmpty()) {
                        true
                    } else {
                        val pairResults = rule.pairs.map { pair ->
                            MovingAverageBitmask.isFastAboveSlow(mask, rule.maType, pair.fast, pair.slow)
                        }
                        val effectiveMode = rule.matchMode ?: if (rule.innerJoin == ConditionLogic.AND) {
                            ConditionMatchMode.ALL
                        } else {
                            ConditionMatchMode.ANY
                        }
                        evaluateMatchCount(pairResults, effectiveMode, rule.minMatchCount)
                    }
                    passed to rule.joinOperator
                }
                val macMatch = if (cfg.maCrossMatchMode != null) {
                    evaluateMatchCount(
                        results = macEvaluations.map { it.first },
                        mode = cfg.maCrossMatchMode,
                        minMatchCount = cfg.maCrossMinMatchCount
                    )
                } else {
                    evaluateJoinedConditions(macEvaluations)
                }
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
     * Evaluates: Current Candle Volume > (N Candles Ago Volume SMA × X)
     * strictly using actual market OHLCV candles for [rule.timeframe].
     */
    fun evaluateVolumeRule(stock: IntradayStock, rule: VolumeConditionRule): Boolean {
        val multiplier = rule.multiplier
        if (!multiplier.isFinite() || multiplier <= 0.0) return false
        val candles = resolveOhlcCandles(stock, rule.timeframe)
        if (candles.isEmpty()) return false
        val currentVolume = candles.last().volume.toDouble()
        if (currentVolume <= 0.0) return false
        val volumeSma = computeVolumeSmaAtOffset(
            candles = candles,
            candlesAgo = rule.candlesAgo,
            smaPeriod = rule.smaPeriod
        ) ?: return false
        if (volumeSma <= 0.0) return false
        return currentVolume > (volumeSma * multiplier)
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
     * Evaluates configurable Price / Moving Average comparisons strictly on real OHLCV candles:
     * e.g. Current Close / Current EMA(N) > Previous Close / Previous EMA(N)
     * and Current Close / Current SMA(N) > Previous Close / Previous SMA(N).
     */
    fun evaluatePriceVsMaRule(stock: IntradayStock, rule: PriceVsMaConditionRule): Boolean {
        val candles = resolveOhlcCandles(stock, rule.timeframe)
        if (candles.isEmpty()) return false
        val period = rule.period.coerceAtLeast(1)
        val leftVal = resolvePriceMaOperandValue(candles, rule.leftOperand, rule.maType, period) ?: return false
        val rightVal = resolvePriceMaOperandValue(candles, rule.rightOperand, rule.maType, period) ?: return false
        if (!leftVal.isFinite() || !rightVal.isFinite()) return false
        return leftVal > rightVal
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

    private fun matchesPreset(stock: IntradayStock, preset: ScreenerPreset): Boolean {
        return when (preset) {
            ScreenerPreset.ALL_ACTIVE -> true
            ScreenerPreset.TOP_GAINERS -> stock.changePercent > 0.0
            ScreenerPreset.TOP_LOSERS -> stock.changePercent < 0.0
            ScreenerPreset.VOLUME_SHOCKERS -> stock.volumeVsWeekAvgPercent >= 25.0 || stock.technicals.volumeRatio >= 1.25
            ScreenerPreset.BREAKOUTS -> stock.technicals.primarySignal in setOf(
                IntradaySignal.VWAP_BREAKOUT,
                IntradaySignal.MACD_BULLISH,
                IntradaySignal.VOLUME_SURGE
            ) || (stock.lastPrice > stock.technicals.vwap && stock.technicals.isMacdBullish)
            ScreenerPreset.NEAR_DAY_HIGH -> {
                val range = (stock.dayHigh - stock.dayLow).coerceAtLeast(0.01)
                ((stock.dayHigh - stock.lastPrice) / range) <= 0.25
            }
            ScreenerPreset.STRONG_BUY_TS -> stock.technicals.technicalRating in setOf(
                ScoreRating.STRONG_BUY, ScoreRating.BUY
            )
            ScreenerPreset.STRONG_FUNDAMENTALS -> stock.fundamentalSummary.fundamentalScore >= 70
        }
    }
}
